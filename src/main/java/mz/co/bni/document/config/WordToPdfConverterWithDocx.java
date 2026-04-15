/*
 * Copyright (c) 2011- 2026 BNI. All rights reserved.
 */
package mz.co.bni.document.config;

/**
 * @author herminio.chissico
 * Created on 4/10/2026
 */

import org.docx4j.Docx4J;
import org.docx4j.fonts.IdentityPlusMapper;
import org.docx4j.fonts.PhysicalFonts;
import org.docx4j.jaxb.Context;
import org.docx4j.model.structure.SectionWrapper;
import org.docx4j.openpackaging.packages.WordprocessingMLPackage;
import org.docx4j.openpackaging.parts.Part;
import org.docx4j.openpackaging.parts.PartName;
import org.docx4j.openpackaging.parts.WordprocessingML.BinaryPartAbstractImage;
import org.docx4j.openpackaging.parts.WordprocessingML.FooterPart;
import org.docx4j.openpackaging.parts.WordprocessingML.HeaderPart;
import org.docx4j.relationships.Relationship;
import org.docx4j.wml.*;
import org.docx4j.XmlUtils;
import org.docx4j.TraversalUtil;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.HashSet;
import java.util.List;
import java.util.Map;

public class WordToPdfConverterWithDocx {

	public void convert(String docxPath, String pdfPath) throws Exception {
		InputStream is = null;
		OutputStream os = null;
		try {
			is = new FileInputStream(docxPath);
			os = new FileOutputStream(pdfPath);
			convert(is, os);
		} finally {
			if (is != null) try { is.close(); } catch (Exception ignored) {}
			if (os != null) try { os.close(); } catch (Exception ignored) {}
		}
	}

	public byte[] convert(byte[] docxBytes) throws Exception {
		InputStream is = null;
		ByteArrayOutputStream os = null;
		try {
			is = new ByteArrayInputStream(docxBytes);
			os = new ByteArrayOutputStream();
			convert(is, os);
			return os.toByteArray();
		} finally {
			if (is != null) try { is.close(); } catch (Exception ignored) {}
			if (os != null) try { os.close(); } catch (Exception ignored) {}
		}
	}

	private void applyZebraStriping(WordprocessingMLPackage wordMLPackage, String evenColor, String oddColor) {
		ObjectFactory factory = Context.getWmlObjectFactory();
		Body body = wordMLPackage.getMainDocumentPart().getJaxbElement().getBody();

		for (Object content : body.getContent()) {
			Object unwrapped = XmlUtils.unwrap(content);

			if (unwrapped instanceof Tbl) {
				Tbl tbl = (Tbl) unwrapped;
				int rowIndex = 0;

				for (Object rowObj : tbl.getContent()) {
					Object rowUnwrapped = XmlUtils.unwrap(rowObj);

					if (rowUnwrapped instanceof Tr) {
						Tr tr = (Tr) rowUnwrapped;
						String color = (rowIndex % 2 == 0) ? evenColor : oddColor;

						for (Object cellObj : tr.getContent()) {
							Object cellUnwrapped = XmlUtils.unwrap(cellObj);

							if (cellUnwrapped instanceof Tc) {
								Tc tc = (Tc) cellUnwrapped;
								TcPr tcPr = tc.getTcPr();
								if (tcPr == null) {
									tcPr = factory.createTcPr();
									tc.setTcPr(tcPr);
								}

								CTShd shading = factory.createCTShd();
								shading.setVal(STShd.CLEAR);
								shading.setFill(color);
								shading.setColor("auto");
								tcPr.setShd(shading);
							}
						}
						rowIndex++;
					}
				}
			}
		}
	}

	private void convert(InputStream is, OutputStream os) throws Exception {
		WordprocessingMLPackage wordMLPackage = WordprocessingMLPackage.load(is);

		IdentityPlusMapper fontMapper = new IdentityPlusMapper();
		wordMLPackage.setFontMapper(fontMapper);

		resolveHeadersFooters(wordMLPackage);
		fixCorruptImages(wordMLPackage);
		fixMissingStyles(wordMLPackage);
		// applyZebraStriping(wordMLPackage, "FFFFFF", "E8F0FE");

		Docx4J.toPDF(wordMLPackage, os);
	}

	private void fixCorruptImages(WordprocessingMLPackage wordMLPackage) throws Exception {
		Map<PartName, Part> partsMap = wordMLPackage.getParts().getParts();
		for (Map.Entry<PartName, Part> entry : partsMap.entrySet()) {
			Part part = entry.getValue();
			if (part instanceof BinaryPartAbstractImage) {
				BinaryPartAbstractImage imagePart = (BinaryPartAbstractImage) part;
				try {
					byte[] original = imagePart.getBytes();
					BufferedImage img = ImageIO.read(new ByteArrayInputStream(original));
					if (img != null) {
						// Re-encode para limpar metadata corrompida
						ByteArrayOutputStream baos = new ByteArrayOutputStream();
						String format = imagePart.getContentType().contains("png") ? "png" : "jpeg";
						ImageIO.write(img, format, baos);
						imagePart.setBinaryData(new ByteArrayInputStream(baos.toByteArray()));
					}
				} catch (Exception e) {
					System.err.println("Aviso: não foi possível corrigir imagem: " + entry.getKey());
				}
			}
		}
	}

	private void fixMissingStyles(WordprocessingMLPackage wordMLPackage) {
		try {
			org.docx4j.openpackaging.parts.WordprocessingML.StyleDefinitionsPart stylesPart =
					wordMLPackage.getMainDocumentPart().getStyleDefinitionsPart();
			if (stylesPart == null) return;

			Styles styles = stylesPart.getJaxbElement();
			if (styles == null) return;

			// Recolhe todos os styleId existentes
			HashSet<String> existingIds = new HashSet<String>();
			for (Style style : styles.getStyle()) {
				if (style.getStyleId() != null) {
					existingIds.add(style.getStyleId());
				}
			}

			// Percorre o documento e encontra styleId referenciados
			Body body = wordMLPackage.getMainDocumentPart().getJaxbElement().getBody();
			HashSet<String> referencedIds = new HashSet<String>();
			collectReferencedStyles(body, referencedIds);

			// Cria stubs para estilos em falta
			ObjectFactory factory = Context.getWmlObjectFactory();
			for (String id : referencedIds) {
				if (!existingIds.contains(id)) {
					System.err.println("Aviso: criando stub para estilo em falta: " + id);
					Style stub = factory.createStyle();
					stub.setStyleId(id);
					stub.setType("paragraph");

					Style.Name name = factory.createStyleName();
					name.setVal(id);
					stub.setName(name);

					// PPr e RPr vazios para evitar NPE
					stub.setPPr(factory.createPPr());
					stub.setRPr(factory.createRPr());

					styles.getStyle().add(stub);
				}
			}
		} catch (Exception e) {
			System.err.println("Aviso: falha ao corrigir estilos: " + e.getMessage());
		}
	}

	private void collectReferencedStyles(Object obj, HashSet<String> ids) {
		try {
			TraversalUtil.CallbackImpl finder = new TraversalUtil.CallbackImpl() {
				@Override
				public List<Object> apply(Object o) {
					if (o instanceof PPr) {
						PPr pPr = (PPr) o;
						if (pPr.getPStyle() != null && pPr.getPStyle().getVal() != null) {
							ids.add(pPr.getPStyle().getVal());
						}
					} else if (o instanceof RPr) {
						RPr rPr = (RPr) o;
						if (rPr.getRStyle() != null && rPr.getRStyle().getVal() != null) {
							ids.add(rPr.getRStyle().getVal());
						}
					} else if (o instanceof TblPr) {
						TblPr tblPr = (TblPr) o;
						if (tblPr.getTblStyle() != null && tblPr.getTblStyle().getVal() != null) {
							ids.add(tblPr.getTblStyle().getVal());
						}
					}
					return null;
				}
			};
			new TraversalUtil(obj, finder);
		} catch (Exception e) {
			System.err.println("Aviso: falha ao percorrer estilos: " + e.getMessage());
		}
	}

	private void resolveHeadersFooters(WordprocessingMLPackage wordMLPackage) {
		List<SectionWrapper> sections = wordMLPackage.getDocumentModel().getSections();

		for (SectionWrapper section : sections) {
			SectPr sectPr = section.getSectPr();
			if (sectPr == null) continue;

			for (Object ref : sectPr.getEGHdrFtrReferences()) {
				String relId = null;

				if (ref instanceof HeaderReference) {
					relId = ((HeaderReference) ref).getId();
				} else if (ref instanceof FooterReference) {
					relId = ((FooterReference) ref).getId();
				}

				if (relId != null) {
					forceLoadPart(wordMLPackage, relId);
				}
			}
		}
	}

	private void forceLoadPart(WordprocessingMLPackage wordMLPackage, String relId) {
		try {
			Relationship rel = wordMLPackage.getMainDocumentPart()
					.getRelationshipsPart()
					.getRelationshipByID(relId);

			if (rel == null) return;

			Part part = wordMLPackage.getMainDocumentPart()
					.getRelationshipsPart()
					.getPart(rel);

			if (part instanceof HeaderPart) {
				((HeaderPart) part).getContent();
			} else if (part instanceof FooterPart) {
				((FooterPart) part).getContent();
			}
		} catch (Exception e) {
			System.err.println("Aviso: falha ao resolver relationship " + relId + ": " + e.getMessage());
		}
	}

	public static void loadFontsFromDirectory(String fontDir) throws Exception {
		File dir = new File(fontDir);
		if (!dir.isDirectory()) return;

		File[] fontFiles = dir.listFiles(new java.io.FilenameFilter() {
			@Override
			public boolean accept(File d, String name) {
				String lower = name.toLowerCase();
				return lower.endsWith(".ttf") || lower.endsWith(".otf");
			}
		});

		if (fontFiles == null) return;

		for (File f : fontFiles) {
			PhysicalFonts.addPhysicalFont(f.toURI());
		}
	}

	public static void main(String[] args) throws Exception {
		new WordToPdfConverterWithDocx().convert("cenario_b_extracto.docx", "output.pdf");
	}
}