package mz.co.bni.document;

import mz.co.bni.document.engine.DocxTemplateProcessor;

import mz.co.bni.document.model.ReportData;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.InputStream;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

/**
 * Motor genérico de geração de documentos.
 *
 * Inspecciona o mapa de dados do {@link } e roteia cada
 * entrada conforme o tipo do valor:
 *
 *   byte[]   → imagem     (altText = chave)
 *   List<?>  → tabela     (prefixo = chave, atributos dos objectos = colunas)
 *   outros   → campo      (placeholder ${chave} = valor.toString())
 *
 * ── Resolução de atributos nas tabelas ───────────────────────────────────────
 *
 * Para cada objecto de uma lista, o engine descobre os atributos por reflexão:
 *   1. Campos declarados na classe (mantém a ordem de declaração)
 *   2. Campos das superclasses (atravessa a hierarquia)
 *
 * Para cada atributo lê o valor por:
 *   1. Getter convencional  → getNomeAtributo()
 *   2. Getter booleano      → isNomeAtributo()
 *   3. Acesso directo ao campo
 *
 * Se o objecto for um Map<String,?>, usa as entradas directamente.
 *
 * ── Uso ──────────────────────────────────────────────────────────────────────
 *
 *   DocumentoEngine engine = DocumentoEngine.create()
 *           .withLibreOffice("C:\\...\\soffice.exe"); // opcional
 *
 *   byte[] pdf = engine.generatePdf(
 *       DocumentoRequest.builder()
 *           .template(stream)
 *           .data("nomeCliente",       "BNI, SA")
 *           .data("movimento",         listaDeMovimentos)
 *           .data("IMAGE_LOGO_BANCO",  logoBytes)
 *           .build()
 *   );
 */
public class DocumentEngine {

	private static final Logger log = LoggerFactory.getLogger(DocumentEngine.class);

	private final DocxTemplateProcessor processor;

	public DocumentEngine() {
		this.processor = new DocxTemplateProcessor();
	}

	// ── Criação ───────────────────────────────────────────────────────────────

	public static DocumentEngine create() {return new DocumentEngine();}

	/** Gera o documento como DOCX. */
	public byte[] generateDocx(Map<String, Object> request, InputStream template) throws Exception {
		ReportData data = classify(request);
		return processor.processar(template, data.getFields(), data.getTables(), data.getImages());
	}

	// ── Classificação do mapa de dados ────────────────────────────────────────

	/**
	 * Percorre o mapa de dados e classifica cada entrada pelo tipo do valor:
	 *   byte[]  → imagem
	 *   List<?> → tabela
	 *   outros  → campo estático
	 */
	private ReportData classify(Map<String, Object> map) {
		Map<String, String> fields = new LinkedHashMap<>();
		Map<String, List<Object>> tables = new LinkedHashMap<>();
		Map<String, byte[]> images = new LinkedHashMap<>();

		for (Map.Entry<String, Object> entry : map.entrySet()) {
			String key = entry.getKey();
			Object value = entry.getValue();

			if (value instanceof byte[]) {
				byte[] bytes = (byte[]) value;
				// byte[] → imagem
				images.put(key, bytes);

			}
			else if (value instanceof List<?>) {
				List<?> list = (List<?>) value;
				tables.put(key, (List<Object>) list);
			}
			else {
				// qualquer outro tipo → campo estático
				fields.put(key, value != null ? value.toString() : "");
			}
		}

		return new ReportData(fields, tables, images);
	}

	// ── Conversão de listas em tabelas ────────────────────────────────────────

	/**
	 * Converte uma List<?> numa lista de mapas { "prefixo.atributo" → "valor" }.
	 *
	 * Os atributos são descobertos automaticamente a partir do primeiro objecto
	 * da lista, pela ordem de declaração dos campos na classe.
	 * Se a lista estiver vazia, devolve uma lista com uma linha em branco
	 * para manter a estrutura visual da tabela no documento.
	 */
	private List<Map<String, String>> convertList(String prefix, List<?> list) {
		if (list == null || list.isEmpty()) {
			log.debug("Tabela '{}' vazia — linha em branco.", prefix);
			List<Map<String, String>> result = new ArrayList<>();
			result.add(new HashMap<>()); // linha em branco
			return result;
		}
		// Descobrir atributos a partir do primeiro objecto
		List<String> attributes = discoverAttributes(list.get(0));

		List<Map<String, String>> mappedRows = new ArrayList<>();
		for (Object obj : list) {
			mappedRows.add(mapObject(obj, prefix, attributes));
		}
		return mappedRows;
	}

	/**
	 * Descobre os atributos de um objecto para usar como colunas da tabela.
	 *
	 * Para Map<String, ?>: usa as chaves do mapa.
	 * Para POJO: usa os campos declarados (mantém a ordem de declaração),
	 *            atravessando a hierarquia de classes (excluindo Object).
	 */
	private List<String> discoverAttributes(Object obj) {
		if (obj instanceof Map<?, ?>) {
			Map<String, Object> map = (Map<String, Object>) obj;
			return map.keySet().stream().map(Object::toString).collect(Collectors.toList());
		}

		List<String> attributes = new ArrayList<>();
		Class<?> clazz = obj.getClass();

		// Atravessar hierarquia de classes (excluir Object)
		List<Class<?>> hierarchy = new ArrayList<>();
		while (clazz != null && clazz != Object.class) {
			hierarchy.add(0, clazz); // superclasse primeiro → preserva ordem lógica
			clazz = clazz.getSuperclass();
		}

		for (Class<?> c : hierarchy) {
			for (Field field : c.getDeclaredFields()) {
				// Ignorar campos sintéticos (gerados pelo compilador) e estáticos
				if (!field.isSynthetic() && !java.lang.reflect.Modifier.isStatic(field.getModifiers())) {
					attributes.add(field.getName());
				}
			}
		}

		return attributes;
	}

	/**
	 * Mapeia um objecto para { "prefixo.atributo" → "valor" }.
	 * Lê cada atributo via getter ou acesso directo ao campo.
	 */
	private Map<String, String> mapObject(Object obj, String prefix, List<String> attributes) {
		Map<String, String> row = new LinkedHashMap<>();
		for (String attribute : attributes) {
			row.put(attribute, readValue(obj, attribute));
		}
		return row;
	}

	/**
	 * Lê o valor de um atributo de um objecto.
	 *
	 * Tenta por esta ordem:
	 *   1. Map.get(atributo)
	 *   2. getter convencional → getNomeAtributo()
	 *   3. getter booleano     → isNomeAtributo()
	 *   4. acesso directo ao campo (incluindo privados e superclasses)
	 */
	@SuppressWarnings("unchecked")
	private String readValue(Object obj, String attribute) {
		if (obj == null)
			return "";

		// 1. Map
		if (obj instanceof Map<?, ?>) {
			Map<String, Object> map = (Map<String, Object>) obj;
			Object val = map.get(attribute);
			return val != null ? val.toString() : "";
		}

		Class<?> clazz = obj.getClass();

		// 2. Getter convencional → getAtributo()
		try {
			Method getter = clazz.getMethod("get" + capitalize(attribute));
			Object val = getter.invoke(obj);
			return val != null ? val.toString() : "";
		}
		catch (NoSuchMethodException ignored) {
		}
		catch (Exception e) {
			log.warn("Erro no getter '{}': {}", attribute, e.getMessage());
		}

		// 3. Getter booleano → isAtributo()
		try {
			Method getter = clazz.getMethod("is" + capitalize(attribute));
			Object val = getter.invoke(obj);
			return val != null ? val.toString() : "";
		}
		catch (NoSuchMethodException ignored) {
		}
		catch (Exception e) {
			log.warn("Erro no is-getter '{}': {}", attribute, e.getMessage());
		}

		// 4. Acesso directo ao campo (atravessa hierarquia)
		Field field = findField(clazz, attribute);
		if (field != null) {
			try {
				field.setAccessible(true);
				Object val = field.get(obj);
				return val != null ? val.toString() : "";
			}
			catch (Exception e) {
				log.warn("Erro ao aceder campo '{}': {}", attribute, e.getMessage());
			}
		}

		log.warn("Atributo '{}' não encontrado em '{}'.", attribute, clazz.getSimpleName());
		return "";
	}

	private Field findField(Class<?> clazz, String name) {
		Class<?> c = clazz;
		while (c != null && c != Object.class) {
			try {return c.getDeclaredField(name);}
			catch (NoSuchFieldException ignored) {c = c.getSuperclass();}
		}
		return null;
	}

	private String capitalize(String s) {
		if (s == null || s.isEmpty())
			return s;
		return Character.toUpperCase(s.charAt(0)) + s.substring(1);
	}

}
