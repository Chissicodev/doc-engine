package mz.co.bni.document.engine;

import org.docx4j.dml.CTBlip;
import org.docx4j.dml.picture.Pic;
import org.docx4j.openpackaging.packages.WordprocessingMLPackage;
import org.docx4j.openpackaging.parts.WordprocessingML.BinaryPartAbstractImage;
import org.docx4j.openpackaging.parts.WordprocessingML.MainDocumentPart;
import org.docx4j.relationships.Relationship;
import org.docx4j.wml.Drawing;
import org.docx4j.wml.P;
import org.docx4j.wml.R;
import org.docx4j.wml.Tbl;
import org.docx4j.wml.Tc;
import org.docx4j.wml.Tr;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.w3c.dom.Element;
import org.w3c.dom.NodeList;

import jakarta.xml.bind.JAXBElement;

import java.util.List;
import java.util.Map;

/**
 * Substitui imagens placeholder no DOCX pelas imagens reais.
 *
 * O template contém imagens com altText específico:
 *   - "IMAGE_LOGO_BANCO"    → logótipo do banco
 *   - "IMAGE_ASSINATURA_1"  → primeira assinatura
 *   - "IMAGE_ASSINATURA_2"  → segunda assinatura
 *
 * O Java passa um mapa { altText → bytes da imagem PNG/JPG }
 * e este motor localiza cada placeholder e substitui o conteúdo binário.
 *
 * Uso:
 *   Map<String, byte[]> imagens = new HashMap<>();
 *   imagens.put("IMAGE_LOGO_BANCO",   Files.readAllBytes(Paths.get("logo.png")));
 *   imagens.put("IMAGE_ASSINATURA_1", Files.readAllBytes(Paths.get("assin1.png")));
 *   imagens.put("IMAGE_ASSINATURA_2", Files.readAllBytes(Paths.get("assin2.png")));
 *   ImageReplacer.substituir(pkg, imagens);
 */
public class ImageReplacer {

	private static final Logger log = LoggerFactory.getLogger(ImageReplacer.class);

	private ImageReplacer() {}

	/**
	 * Percorre todos os drawings do documento, localiza os que têm o altText
	 * correspondente a uma chave do mapa e substitui a imagem binária.
	 *
	 * @param pkg     pacote DOCX já carregado
	 * @param imagens mapa { "IMAGE_LOGO_BANCO" → bytes PNG/JPG }
	 */
	public static void substituir(WordprocessingMLPackage pkg, Map<String, byte[]> imagens) throws Exception {

		if (imagens == null || imagens.isEmpty())
			return;

		MainDocumentPart doc = pkg.getMainDocumentPart();

		for (Object elem : doc.getContent()) {
			percorrerElemento(elem, pkg, imagens);
		}
	}

	private static void percorrerParagrafo(P paragrafo, WordprocessingMLPackage pkg, Map<String, byte[]> imagens) throws Exception {

		for (Object runObj : paragrafo.getContent()) {
			R run = desempacotar(runObj, R.class);
			if (run == null)
				continue;

			for (Object conteudo : run.getContent()) {
				Drawing drawing = desempacotar(conteudo, Drawing.class);
				if (drawing == null)
					continue;

				for (Object drawingItem : drawing.getAnchorOrInline()) {
					String altText = extrairAltText(drawingItem);
					if (altText == null)
						continue;

					byte[] novaImagem = imagens.get(altText);
					if (novaImagem == null)
						continue;

					log.info("A substituir imagem: altText='{}'", altText);
					substituirImagem(pkg, drawingItem, novaImagem);
				}
			}
		}
	}


	private static void percorrerElemento(Object elem, WordprocessingMLPackage pkg, Map<String, byte[]> imagens) throws Exception {

		// Parágrafo
		P paragrafo = desempacotar(elem, P.class);
		if (paragrafo != null) {
			percorrerParagrafo(paragrafo, pkg, imagens);
			return;
		}

		// Tabela → percorrer linhas → células → parágrafos
		Tbl tabela = desempacotar(elem, Tbl.class);
		if (tabela != null) {
			for (Object rowObj : tabela.getContent()) {
				Tr linha = desempacotar(rowObj, Tr.class);
				if (linha == null)
					continue;
				for (Object celulaObj : linha.getContent()) {
					Tc celula = desempacotar(celulaObj, Tc.class);
					if (celula == null)
						continue;
					for (Object parObj : celula.getContent()) {
						P par = desempacotar(parObj, P.class);
						if (par != null)
							percorrerParagrafo(par, pkg, imagens);
					}
				}
			}
		}
	}



	/**
	 * Extrai o altText (name/description) de um drawing inline ou anchor.
	 */
	private static String extrairAltText(Object drawingItem) {
		try {
			// Usar reflexão para aceder ao docPr (que contém o altText)
			// tanto em Inline como em Anchor
			java.lang.reflect.Method getDocPr = drawingItem.getClass().getMethod("getDocPr");
			Object docPr = getDocPr.invoke(drawingItem);
			if (docPr == null)
				return null;

			java.lang.reflect.Method getDescr = docPr.getClass().getMethod("getDescr");
			Object descr = getDescr.invoke(docPr);
			if (descr instanceof String s && !s.isBlank())
				return s;

			java.lang.reflect.Method getName = docPr.getClass().getMethod("getName");
			Object name = getName.invoke(docPr);
			if (name instanceof String s && !s.isBlank())
				return s;

		}
		catch (Exception e) {
			// Drawing sem docPr — ignorar
		}
		return null;
	}

	/**
	 * Substitui o conteúdo binário da imagem mantendo as dimensões do placeholder.
	 */
	private static void substituirImagem(WordprocessingMLPackage pkg, Object drawingItem, byte[] novaImagemBytes) throws Exception {

		// Extrair o blip (referência à imagem) via reflexão
		String embedId = extrairEmbedId(drawingItem);
		if (embedId == null) {
			log.warn("Não foi possível extrair embedId do drawing.");
			return;
		}

		// Adicionar a nova imagem ao pacote e obter o novo ID de relação
		BinaryPartAbstractImage imagePart = BinaryPartAbstractImage.createImagePart(pkg, novaImagemBytes);

		Relationship novaRelacao = imagePart.getSourceRelationships().get(0);
		String novoEmbedId = novaRelacao.getId();

		// Actualizar o blip com o novo ID
		actualizarBlip(drawingItem, embedId, novoEmbedId);

		log.debug("Imagem substituída: {} → {}", embedId, novoEmbedId);
	}

	private static String extrairEmbedId(Object drawingItem) {
		try {
			// Navegar: drawing → graphic → graphicData → pic → blipFill → blip
			java.lang.reflect.Method getGraphic = drawingItem.getClass().getMethod("getGraphic");
			Object graphic = getGraphic.invoke(drawingItem);

			java.lang.reflect.Method getGraphicData = graphic.getClass().getMethod("getGraphicData");
			Object graphicData = getGraphicData.invoke(graphic);

			java.lang.reflect.Method getPic = graphicData.getClass().getMethod("getPic");
			Object pic = getPic.invoke(graphicData);
			if (pic == null) {
				// Tentar via lista de any
				java.lang.reflect.Method getAny = graphicData.getClass().getMethod("getAny");
				List<?> any = (List<?>) getAny.invoke(graphicData);
				for (Object item : any) {
					if (item instanceof Pic p) {
						return p.getBlipFill().getBlip().getEmbed();
					}
					if (item instanceof JAXBElement<?> jaxb && jaxb.getValue() instanceof Pic p) {
						return p.getBlipFill().getBlip().getEmbed();
					}
				}
				return null;
			}
			return ((Pic) pic).getBlipFill().getBlip().getEmbed();

		}
		catch (Exception e) {
			log.warn("Erro ao extrair embedId: {}", e.getMessage());
			return null;
		}
	}

	private static void actualizarBlip(Object drawingItem, String embedIdAntigo, String novoEmbedId) {
		try {
			java.lang.reflect.Method getGraphic = drawingItem.getClass().getMethod("getGraphic");
			Object graphic = getGraphic.invoke(drawingItem);
			java.lang.reflect.Method getGraphicData = graphic.getClass().getMethod("getGraphicData");
			Object graphicData = getGraphicData.invoke(graphic);

			java.lang.reflect.Method getAny = graphicData.getClass().getMethod("getAny");
			List<?> any = (List<?>) getAny.invoke(graphicData);

			for (Object item : any) {
				Pic pic = null;
				if (item instanceof Pic p)
					pic = p;
				else if (item instanceof JAXBElement<?> jaxb && jaxb.getValue() instanceof Pic p)
					pic = p;

				if (pic != null) {
					CTBlip blip = pic.getBlipFill().getBlip();
					if (embedIdAntigo.equals(blip.getEmbed())) {
						blip.setEmbed(novoEmbedId);
					}
				}
			}
		}
		catch (Exception e) {
			log.warn("Erro ao actualizar blip: {}", e.getMessage());
		}
	}

	@SuppressWarnings("unchecked")
	private static <T> T desempacotar(Object obj, Class<T> tipo) {
		if (tipo.isInstance(obj))
			return tipo.cast(obj);
		if (obj instanceof JAXBElement<?> jaxb && tipo.isInstance(jaxb.getValue()))
			return tipo.cast(jaxb.getValue());
		return null;
	}
}
