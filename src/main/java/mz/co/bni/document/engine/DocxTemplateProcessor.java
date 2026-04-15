package mz.co.bni.document.engine;

import org.docx4j.XmlUtils;
import org.docx4j.jaxb.XPathBinderAssociationIsPartialException;
import org.docx4j.openpackaging.packages.WordprocessingMLPackage;
import org.docx4j.openpackaging.parts.PartName;
import org.docx4j.openpackaging.parts.WordprocessingML.FooterPart;
import org.docx4j.openpackaging.parts.WordprocessingML.MainDocumentPart;
import org.docx4j.relationships.Relationship;
import org.docx4j.wml.*;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import javax.xml.bind.JAXBElement;
import javax.xml.bind.JAXBException;
import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Generic DOCX template processing engine - OPTIMIZED.
 *
 * Performance improvements:
 *   - Cache de atributos descobertos por reflexão
 *   - Cache de métodos getters/is-getters
 *   - Substituição de text com Pattern/Matcher (mais rápido que replace em loop)
 *   - Fusão de runs otimizada (single-pass quando possível)
 *   - Pré-compilação de expressões regulares
 */
public class DocxTemplateProcessor {

	private static final Logger log = LoggerFactory.getLogger(DocxTemplateProcessor.class);

	private static final String PH_INICIO = "${";
	private static final String PH_FIM = "}";
	
	// Static caches for reuse between calls
	private static final Map<Class<?>, List<String>> ATTRIBUTES_CACHE = new ConcurrentHashMap<>();
	private static final Map<String, Method> GETTER_CACHE = new ConcurrentHashMap<>();
	private static final Map<String, Field> FIELD_CACHE = new ConcurrentHashMap<>();
	
	// Pre-compiled pattern for placeholder replacement
	private static final Pattern PLACEHOLDER_PATTERN = Pattern.compile("\\$\\{([^}]+)\\}");

	// ─────────────────────────────────────────────────────────────────────────
	// Public API
	// ─────────────────────────────────────────────────────────────────────────

	public byte[] process(InputStream templateStream, Map<String, String> fields, Map<String, List<Object>> variableTables) throws Exception {
		return process(templateStream, fields, variableTables, new HashMap<>());
	}

	public byte[] process(InputStream templateStream, Map<String, String> fields, Map<String, List<Object>> variableTables,
			Map<String, byte[]> images) throws Exception {

		log.info("Processando template — {} fields, {} tabelas, {} images", fields.size(), variableTables.size(), images.size());

		WordprocessingMLPackage pkg = WordprocessingMLPackage.load(templateStream);
		MainDocumentPart doc = pkg.getMainDocumentPart();

		// 1. Fundir runs fragmentados em todo o documento (corpo + footer)
		//    Deve ser o PRIMEIRO passo — antes de qualquer substituição
		mergeFragmentedRuns(doc);
		mergeFragmentedRunsInFooter(pkg);

		// 2. Tabelas variáveis
		for (Map.Entry<String, List<Object>> e : variableTables.entrySet()) {
			processVariableTable(doc, e.getKey(), e.getValue());
		}

		// 3. Campos de text no corpo - usando substituição optimizada
		replaceInNodesOptimized(doc.getJAXBNodesViaXPath("//w:t", false), fields);

		// 4. Campos de text no footer
		replaceInFooter(pkg, fields);

		// 5. Imagens
		if (!images.isEmpty()) {
			ImageReplacer.substituir(pkg, images);
		}

		ByteArrayOutputStream out = new ByteArrayOutputStream();

		pkg.save(out);
		log.info("Template processado — {} bytes", out.size());
		return out.toByteArray();
	}

	// ─────────────────────────────────────────────────────────────────────────
	// Merging of Fragmented Runs
	// ─────────────────────────────────────────────────────────────────────────

	/**
	 * Percorre todos os parágrafos do documento e funde runs consecutivos
	 * que em conjunto formam um placeholder ${...}.
	 *
	 * Algoritmo:
	 *  1. Para cada parágrafo, concatenar o text de todos os runs → string total
	 *  2. Se a string total contém ${...}, percorrer os runs e fusionar os que
	 *     fazem parte de um placeholder incompleto no run anterior
	 *  3. Manter a formatação (RPr) do primeiro run do grupo
	 */
	private void mergeFragmentedRuns(MainDocumentPart doc) throws JAXBException, XPathBinderAssociationIsPartialException {
		List<Object> paragraphs = doc.getJAXBNodesViaXPath("//w:p", false);
		int total = 0;
		for (Object parObj : paragraphs) {
			P p = unpack(parObj, P.class);
			if (p != null)
				total += mergeRunsInParagraph(p);
		}
		if (total > 0)
			log.debug("Runs fundidos no corpo: {}", total);
	}

	private void mergeFragmentedRunsInFooter(WordprocessingMLPackage pkg) {
		try {
			for (Relationship r : pkg.getMainDocumentPart().getRelationshipsPart().getRelationships().getRelationship()) {
				if (!r.getType().contains("footer"))
					continue;
				FooterPart footer = (FooterPart) pkg.getParts().get(new PartName("/" + r.getTarget()));
				if (footer == null)
					continue;
				List<Object> paragraphs = footer.getJAXBNodesViaXPath("//w:p", false);
				for (Object parObj : paragraphs) {
					P p = unpack(parObj, P.class);
					if (p != null)
						mergeRunsInParagraph(p);
				}
			}
		}
		catch (Exception e) {
			log.warn("Erro ao fundir runs no footer: {}", e.getMessage());
		}
	}

	/**
	 * Funde runs fragmentados num único parágrafo.
	 * Devolve o número de fusões realizadas.
	 */
	private int mergeRunsInParagraph(P paragraph) {
		List<Object> content = paragraph.getContent();

		// Verificar se há algum placeholder potencialmente fragmentado
		String textTotal = extractTextFromParagraph(content);
		if (!textTotal.contains("$"))
			return 0;

		int merges = 0;
		boolean changed = true;

		while (changed) {
			changed = false;

			List<R> runs = new ArrayList<>();
			List<Integer> indexs = new ArrayList<>();

			// Recolher todos os runs e os seus índices no conteúdo do parágrafo
			for (int i = 0; i < content.size(); i++) {
				R r = unpack(content.get(i), R.class);
				if (r != null) {
					runs.add(r);
					indexs.add(i);
				}
			}

			// Procurar par de runs consecutivos que precisam de fusão
			for (int i = 0; i < runs.size() - 1; i++) {
				String currentText = extractTextFromRun(runs.get(i));
				String nextText = extractTextFromRun(runs.get(i + 1));
				String combined = currentText + nextText;

				boolean needsMerge =
						// Caso 1: "${" aberto sem "}" → placeholder incompleto
						(currentText.contains(PH_INICIO) && !currentText.contains(PH_FIM)) ||
								// Caso 2: "$" no fim do run actual e "{" no início do seguinte
								(currentText.endsWith("$") && nextText.startsWith("{")) ||
								// Caso 3: "$" isolado e o seguinte começa com "{"
								(currentText.equals("$") && nextText.contains("{")) ||
								// Caso 4: combinação dos dois fecha um placeholder
								(!combined.contains(PH_INICIO)
										? false
										: combined.indexOf(PH_FIM, combined.indexOf(PH_INICIO)) > 0 && !currentText.contains(PH_INICIO));

				if (needsMerge) {
					mergeTwoRuns(runs.get(i), runs.get(i + 1), content, indexs.get(i + 1));
					changed = true;
					merges++;
					break; // recomeçar após cada fusão
				}
			}
		}

		return merges;
	}

	/**
	 * Funde nextRun em currentRun: concatena o text e remove nextRun da lista.
	 * Mantém a formatação (RPr) do currentRun.
	 */
	private void mergeTwoRuns(R currentRun, R nextRun, List<Object> content, int idxSeguinte) {
		// Encontrar o nó Text no currentRun
		Text currentText = null;
		for (Object c : currentRun.getContent()) {
			Text t = unpack(c, Text.class);
			if (t != null) {
				currentText = t;
				break;
			}
		}

		// Texto do nextRun
		String extraText = extractTextFromRun(nextRun);

		if (currentText != null) {
			String novoTexto = currentText.getValue() + extraText;
			currentText.setValue(novoTexto);
			// Garantir preserve de espaços
			currentText.setSpace("preserve");
		}
		else {
			// currentRun sem Text — adicionar novo
			Text novoTexto = new Text();
			novoTexto.setValue(extractTextFromRun(currentRun) + extraText);
			novoTexto.setSpace("preserve");
			currentRun.getContent().add(novoTexto);
		}

		// Remover o nextRun
		content.remove(idxSeguinte);
	}

	// ─────────────────────────────────────────────────────────────────────────
	// Variable Tables
	// ─────────────────────────────────────────────────────────────────────────

	private void processVariableTable(MainDocumentPart doc, String prefix, List<Object> objects) {
		String marker = PH_INICIO + prefix + ".";

		for (Object elem : doc.getContent()) {
			Tbl tabela = unpack(elem, Tbl.class);
			if (tabela == null)
				continue;

			List<Object> rows = tabela.getContent();
			int modelIndex = -1;
			Tr modelRow = null;

			for (int i = 0; i < rows.size(); i++) {
				Tr tr = unpack(rows.get(i), Tr.class);
				if (tr != null && containsText(tr, marker)) {
					modelRow = tr;
					modelIndex = i;
					break;
				}
			}

			if (modelRow == null)
				continue;

			// Colunas extraídas dos placeholders da linha-modelo do template
			List<String> columns = extractColumns(modelRow, prefix);
			List<Tr> generated = new ArrayList<>();
			if (objects.isEmpty()) {
				Tr clone = clone(modelRow);
				Map<String, String> empty = new LinkedHashMap<>();
				for (String c : columns)
					empty.put(prefix + "." + c, "");
				traverseTexts(clone, empty);
				generated.add(clone);
			}
			else {
				for (Object obj : objects) {
					Tr clone = clone(modelRow);
					mergeRunsInRow(clone);
					Map<String, String> mapped = new LinkedHashMap<>();
					for (String col : columns)
						mapped.put(prefix + "." + col, readValue(obj, col));
					traverseTexts(clone, mapped);
					generated.add(clone);
				}
			}

			rows.remove(modelIndex);
			rows.addAll(modelIndex, generated);
			return;
		}

	}

	/**
	 * Lê o value de um atributo do objecto - VERSÃO OTIMIZADA COM CACHE.
	 * Tenta: Map → getter (com cache) → is-getter (com cache) → campo directo (com cache).
	 */
	private String readValue(Object obj, String column) {
		if (obj == null)
			return "";

		if (obj instanceof Map<?, ?>) {
			Map mapa = (Map) obj;
			Object val = mapa.get(column);
			return val != null ? val.toString() : "";
		}

		Class<?> cls = obj.getClass();
		String capitalized = capitalize(column);

		// 1. Getter convencional (com cache)
		Method getter = getGetterFromCache(cls, "get" + capitalized);
		if (getter != null) {
			try {
				Object val = getter.invoke(obj);
				return val != null ? val.toString() : "";
			} catch (Exception e) {
				log.warn("getter '{}': {}", column, e.getMessage());
			}
		}

		// 2. Getter booleano (com cache)
		Method isGetter = getGetterFromCache(cls, "is" + capitalized);
		if (isGetter != null) {
			try {
				Object val = isGetter.invoke(obj);
				return val != null ? val.toString() : "";
			} catch (Exception e) {
				log.warn("is-getter '{}': {}", column, e.getMessage());
			}
		}

		// 3. Campo directo (com cache)
		Field campo = getFieldFromCache(cls, column);
		if (campo != null) {
			try {
				campo.setAccessible(true);
				Object val = campo.get(obj);
				return val != null ? val.toString() : "";
			} catch (Exception e) {
				log.warn("campo '{}': {}", column, e.getMessage());
			}
		}

		log.warn("Atributo '{}' não encontrado em '{}'.", column, cls.getSimpleName());
		return "";
	}

	/**
	 * Obtém getter do cache ou descobre via reflexão e guarda no cache.
	 */
	private Method getGetterFromCache(Class<?> cls, String methodName) {
		String cacheKey = cls.getName() + "#" + methodName;
		Method method = GETTER_CACHE.get(cacheKey);
		
		if (method != null) {
			return method;
		}
		
		try {
			method = cls.getMethod(methodName);
			GETTER_CACHE.put(cacheKey, method);
			return method;
		} catch (NoSuchMethodException e) {
			GETTER_CACHE.put(cacheKey, null); // Cache negative resultBuffer
			return null;
		}
	}

	/**
	 * Obtém campo do cache ou descobre via reflexão e guarda no cache.
	 */
	private Field getFieldFromCache(Class<?> cls, String fieldName) {
		String cacheKey = cls.getName() + "#" + fieldName;
		Field field = FIELD_CACHE.get(cacheKey);
		
		if (field != null) {
			return field;
		}
		
		Class<?> current = cls;
		while (current != null && current != Object.class) {
			try {
				field = current.getDeclaredField(fieldName);
				FIELD_CACHE.put(cacheKey, field);
				return field;
			} catch (NoSuchFieldException ignored) {
				current = current.getSuperclass();
			}
		}
		
		FIELD_CACHE.put(cacheKey, null); // Cache negative resultBuffer
		return null;
	}

	private String capitalize(String s) {
		return (s == null || s.isEmpty()) ? s : Character.toUpperCase(s.charAt(0)) + s.substring(1);
	}

	private void mergeRunsInRow(Tr linha) {
		for (Object co : linha.getContent()) {
			Tc c = unpack(co, Tc.class);
			if (c == null)
				continue;
			for (Object po : c.getContent()) {
				P p = unpack(po, P.class);
				if (p != null)
					mergeRunsInParagraph(p);
			}
		}
	}

	/**
	 * Extrai os nomes das columns a partir dos placeholders ${prefix.column}
	 * presentes na linha-modelo, pela ordem de aparição.
	 */
	private List<String> extractColumns(Tr modelRow, String prefix) {
		String marker = PH_INICIO + prefix + ".";
		List<String> columns = new ArrayList<>();

		for (Object cellObj : modelRow.getContent()) {
			Tc cell = unpack(cellObj, Tc.class);
			if (cell == null)
				continue;
			for (Object parObj : cell.getContent()) {
				P p = unpack(parObj, P.class);
				if (p == null)
					continue;
				String text = extractTextFromParagraph(p.getContent());
				int pos = 0;
				while (pos < text.length()) {
					int ini = text.indexOf(marker, pos);
					if (ini == -1)
						break;
					int fim = text.indexOf(PH_FIM, ini + marker.length());
					if (fim == -1)
						break;
					String column = text.substring(ini + marker.length(), fim);
					if (!columns.contains(column))
						columns.add(column);
					pos = fim + 1;
				}
			}
		}
		return columns;
	}

	private Tr clone(Tr original) {
		try {
			return (Tr) XmlUtils.deepCopy(original);
		}
		catch (Exception e) {
			throw new RuntimeException("Falha ao clone linha de tabela", e);
		}
	}

	private void replaceNaLinha(Tr linha, Map<String, String> data, String prefix) {
		Map<String, String> mapped = new LinkedHashMap<>();
		data.forEach((k, v) -> mapped.put(prefix + "." + k, v));
		// Fundir runs fragmentados na linha clonada também
		for (Object cellObj : linha.getContent()) {
			Tc cell = unpack(cellObj, Tc.class);
			if (cell == null)
				continue;
			for (Object parObj : cell.getContent()) {
				P p = unpack(parObj, P.class);
				if (p != null)
					mergeRunsInParagraph(p);
			}
		}
		traverseTexts(linha, mapped);
	}

	// ─────────────────────────────────────────────────────────────────────────
	// Text Replacement (OPTIMIZED)
	// ─────────────────────────────────────────────────────────────────────────

	/**
	 * Versão optimizada da substituição de text.
	 * Usa Pattern/Matcher para substituição em uma única passagem.
	 */
	private void replaceInNodesOptimized(List<Object> nodes, Map<String, String> data) {
		for (Object no : nodes) {
			Text t = unpack(no, Text.class);
			if (t == null && no instanceof Text)
				t = (Text) no;
			if (t != null && t.getValue() != null && t.getValue().contains(PH_INICIO)) {
				t.setValue(replaceNaStringOptimizado(t.getValue(), data));
			}
		}
	}

	private void replaceInFooter(WordprocessingMLPackage pkg, Map<String, String> fields) {
		try {
			for (Relationship r : pkg.getMainDocumentPart().getRelationshipsPart().getRelationships().getRelationship()) {
				if (!r.getType().contains("footer"))
					continue;
				try {
					FooterPart footer = (FooterPart) pkg.getParts().get(new PartName("/" + r.getTarget()));
					if (footer != null) {
						replaceInNodesOptimized(footer.getJAXBNodesViaXPath("//w:t", false), fields);
					}
				}
				catch (Exception ex) {
					log.warn("Rodapé ignorado: {}", ex.getMessage());
				}
			}
		}
		catch (Exception e) {
			log.warn("Erro ao process footers: {}", e.getMessage());
		}
	}

	private void traverseTexts(Tr linha, Map<String, String> data) {
		for (Object cellObj : linha.getContent()) {
			Tc cell = unpack(cellObj, Tc.class);
			if (cell == null)
				continue;
			for (Object parObj : cell.getContent()) {
				P paragraph = unpack(parObj, P.class);
				if (paragraph == null)
					continue;
				for (Object runObj : paragraph.getContent()) {
					R run = unpack(runObj, R.class);
					if (run == null)
						continue;
					for (Object content : run.getContent()) {
						Text t = unpack(content, Text.class);
						if (t != null && t.getValue() != null && t.getValue().contains(PH_INICIO)) {
							t.setValue(replaceNaStringOptimizado(t.getValue(), data));
						}
					}
				}
			}
		}
	}

	/**
	 * Versão antiga - mantida para compatibilidade.
	 */
	private void replaceEmNos(List<Object> nodes, Map<String, String> data) {
		replaceInNodesOptimized(nodes, data);
	}

	/**
	 * Substituição optimizada usando Pattern/Matcher.
	 * Encontra todos os placeholders numa única passagem e substitui.
	 */
	private String replaceNaStringOptimizado(String text, Map<String, String> data) {
		if (text == null || !text.contains(PH_INICIO)) {
			return text;
		}
		
		StringBuffer resultBuffer = new StringBuffer();
		Matcher matcher = PLACEHOLDER_PATTERN.matcher(text);
		
		while (matcher.find()) {
			String key = matcher.group(1);
			String value = data.get(key);
			String replacement = (value != null) ? value : "";
			matcher.appendReplacement(resultBuffer, Matcher.quoteReplacement(replacement));
		}
		matcher.appendTail(resultBuffer);
		
		return resultBuffer.toString();
	}

	/**
	 * Versão antiga - mantida para compatibilidade.
	 */
	private String replaceNaString(String text, Map<String, String> data) {
		return replaceNaStringOptimizado(text, data);
	}

	// ─────────────────────────────────────────────────────────────────────────
	// Utilities
	// ─────────────────────────────────────────────────────────────────────────

	private boolean containsText(Tr linha, String text) {
		for (Object cellObj : linha.getContent()) {
			Tc cell = unpack(cellObj, Tc.class);
			if (cell == null)
				continue;
			for (Object parObj : cell.getContent()) {
				P paragraph = unpack(parObj, P.class);
				if (paragraph == null)
					continue;
				for (Object runObj : paragraph.getContent()) {
					R run = unpack(runObj, R.class);
					if (run == null)
						continue;
					for (Object content : run.getContent()) {
						Text t = unpack(content, Text.class);
						if (t != null && t.getValue() != null && t.getValue().contains(text))
							return true;
					}
				}
			}
		}
		return false;
	}

	private String extractTextFromRun(R run) {
		StringBuilder sb = new StringBuilder();
		for (Object c : run.getContent()) {
			Text t = unpack(c, Text.class);
			if (t != null && t.getValue() != null)
				sb.append(t.getValue());
		}
		return sb.toString();
	}

	/**
	 * Extrai as keys da linha-modelo a partir dos placeholders ${prefix.key}
	 * e devolve um mapa com todas as keys com value em branco.
	 * Usado quando a lista de data está vazia.
	 */
	private Map<String, String> extractKeysFromModel(Tr modelRow, String prefix) {
		Map<String, String> linhaVazia = new LinkedHashMap<>();
		String marker = PH_INICIO + prefix + ".";   // ← aspas no ponto

		for (Object cellObj : modelRow.getContent()) {
			Tc cell = unpack(cellObj, Tc.class);
			if (cell == null)
				continue;
			for (Object parObj : cell.getContent()) {
				P p = unpack(parObj, P.class);
				if (p == null)
					continue;
				for (Object runObj : p.getContent()) {
					R run = unpack(runObj, R.class);
					if (run == null)
						continue;
					String textRun = extractTextFromRun(run);
					if (textRun.contains(marker)) {
						int inicio = textRun.indexOf(marker) + marker.length();
						int fim = textRun.indexOf(PH_FIM, inicio);
						if (fim > inicio) {
							String key = textRun.substring(inicio, fim);
							linhaVazia.put(key, "");
						}
					}
				}
			}
		}
		return linhaVazia;
	}

	private String extractTextFromParagraph(List<Object> content) {
		StringBuilder sb = new StringBuilder();
		for (Object obj : content) {
			R run = unpack(obj, R.class);
			if (run != null)
				sb.append(extractTextFromRun(run));
		}
		return sb.toString();
	}

	@SuppressWarnings("unchecked")
	private <T> T unpack(Object obj, Class<T> tipo) {
		if (tipo.isInstance(obj))
			return tipo.cast(obj);
		if (obj instanceof JAXBElement<?>) {
			JAXBElement<?> jaxb = (JAXBElement<?>) obj;
			if (tipo.isInstance(jaxb.getValue()))
				return tipo.cast(jaxb.getValue());
		}
		return null;
	}
}
