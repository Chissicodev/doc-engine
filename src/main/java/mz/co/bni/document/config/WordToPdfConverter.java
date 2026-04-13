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
import org.docx4j.model.structure.SectionWrapper;
import org.docx4j.openpackaging.packages.WordprocessingMLPackage;
import org.docx4j.openpackaging.parts.WordprocessingML.FooterPart;
import org.docx4j.openpackaging.parts.WordprocessingML.HeaderPart;
import org.docx4j.relationships.Relationship;
import org.docx4j.wml.FooterReference;
import org.docx4j.wml.HeaderReference;
import org.docx4j.wml.SectPr;

import java.io.*;
import java.util.List;

public class WordToPdfConverter {

	public void convert(String docxPath, String pdfPath) throws Exception {
		try (InputStream is = new FileInputStream(docxPath);
				OutputStream os = new FileOutputStream(pdfPath)) {
			convert(is, os);
		}
	}

	public byte[] convert(byte[] docxBytes) throws Exception {
		try (InputStream is = new ByteArrayInputStream(docxBytes);
				ByteArrayOutputStream os = new ByteArrayOutputStream()) {
			convert(is, os);
			return os.toByteArray();
		}
	}

	private void convert(InputStream is, OutputStream os) throws Exception {
		WordprocessingMLPackage wordMLPackage = WordprocessingMLPackage.load(is);

		IdentityPlusMapper fontMapper = new IdentityPlusMapper();
		wordMLPackage.setFontMapper(fontMapper);

		resolveHeadersFooters(wordMLPackage);

		Docx4J.toPDF(wordMLPackage, os);
	}

	private void resolveHeadersFooters(WordprocessingMLPackage wordMLPackage) {
		List<SectionWrapper> sections = wordMLPackage.getDocumentModel().getSections();

		for (SectionWrapper section : sections) {
			SectPr sectPr = section.getSectPr();
			if (sectPr == null) continue;

			// HeaderReference e FooterReference são classes top-level em org.docx4j.wml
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

			var part = wordMLPackage.getMainDocumentPart()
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

		File[] fontFiles = dir.listFiles((d, name) -> {
			String lower = name.toLowerCase();
			return lower.endsWith(".ttf") || lower.endsWith(".otf");
		});

		if (fontFiles == null) return;

		for (File f : fontFiles) {
			PhysicalFonts.addPhysicalFont(f.toURI());
		}
	}

	public static void main(String[] args) throws Exception {
//		if (args.length < 2) {
//			System.out.println("Uso: WordToPdfConverter <input.docx> <output.pdf>");
//			return;
//		}
		new WordToPdfConverter().convert("cenario_b_extracto.docx", "output.pdf");
//		System.out.println("PDF gerado com sucesso: " + args[1]);
	}
}