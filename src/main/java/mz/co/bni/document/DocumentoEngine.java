package mz.co.bni.document;

import mz.co.bni.document.engine.DocxTemplateProcessor;
import mz.co.bni.document.engine.LibreOfficeConverter;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.*;

/**
 * Motor genérico de geração de documentos.
 *
 * Inspecciona o mapa de dados do {@link DocumentoRequest} e roteia cada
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
 * Se o objecto for um Map<String, ?>, usa as entradas directamente.
 *
 * ── Uso ──────────────────────────────────────────────────────────────────────
 *
 *   DocumentoEngine engine = DocumentoEngine.criar()
 *           .comLibreOffice("C:\\...\\soffice.exe"); // opcional
 *
 *   byte[] pdf = engine.gerarPdf(
 *       DocumentoRequest.builder()
 *           .template(stream)
 *           .dado("nomeCliente",       "BNI, SA")
 *           .dado("movimento",         listaDeMovimentos)
 *           .dado("IMAGE_LOGO_BANCO",  logoBytes)
 *           .build()
 *   );
 */
public class DocumentoEngine {

	private static final Logger log = LoggerFactory.getLogger(DocumentoEngine.class);

	private final DocxTemplateProcessor processor;
	private LibreOfficeConverter loConverter;

	private DocumentoEngine() {
		this.processor = new DocxTemplateProcessor();
	}

	// ── Criação ───────────────────────────────────────────────────────────────

	public static DocumentoEngine criar() {return new DocumentoEngine();}

	/**
	 * Configura o LibreOffice para conversão PDF.
	 *
	 * Windows instalado : "C:\\Program Files\\LibreOffice\\program\\soffice.exe"
	 * Windows portable  : "C:\\Tools\\LibreOfficePortable\\App\\libreoffice\\program\\soffice.exe"
	 * Linux             : "/usr/bin/soffice"
	 */
	public DocumentoEngine comLibreOffice(String sofficeExe) {
		this.loConverter = new LibreOfficeConverter(sofficeExe);
		log.info("LibreOffice configurado: {}", sofficeExe);
		return this;
	}

	// ── Geração ───────────────────────────────────────────────────────────────

	/** Gera o documento como DOCX. */
	public byte[] gerarDocx(DocumentoRequest request) throws Exception {
		Dados dados = classificar(request.getDados());

		log.info("Gerando DOCX — {} campos, {} tabelas, {} imagens", dados.campos.size(), dados.tabelas.size(), dados.imagens.size());

		return processor.processar(request.getTemplate(), dados.campos, dados.tabelas, dados.imagens);
	}

	/** Gera o documento como PDF via LibreOffice. */
	public byte[] gerarPdf(DocumentoRequest request) throws Exception {
		if (loConverter == null)
			throw new IllegalStateException("LibreOffice não configurado. Use .comLibreOffice(caminho)");
		return loConverter.converter(gerarDocx(request));
	}

	/**
	 * Gera DOCX e PDF sem processar o template duas vezes.
	 * Se LibreOffice não estiver configurado, pdf será null.
	 */
	public Resultado gerarDocxEPdf(DocumentoRequest request) throws Exception {
		byte[] docx = gerarDocx(request);
		byte[] pdf = loConverter != null ? loConverter.converter(docx) : null;
		return new Resultado(docx, pdf);
	}

	// ── Classificação do mapa de dados ────────────────────────────────────────

	/**
	 * Percorre o mapa de dados e classifica cada entrada pelo tipo do valor:
	 *   byte[]  → imagem
	 *   List<?> → tabela
	 *   outros  → campo estático
	 */
	private Dados classificar(Map<String, Object> mapa) {
		Map<String, String> campos = new LinkedHashMap<>();
		Map<String, List<Map<String, String>>> tabelas = new LinkedHashMap<>();
		Map<String, byte[]> imagens = new LinkedHashMap<>();

		for (Map.Entry<String, Object> entry : mapa.entrySet()) {
			String chave = entry.getKey();
			Object valor = entry.getValue();

			if (valor instanceof byte[] bytes) {
				// byte[] → imagem
				imagens.put(chave, bytes);
				log.debug("Classificado como imagem: '{}'", chave);

			}
			else if (valor instanceof List<?> lista) {
				// List<?> → tabela variável
				tabelas.put(chave, converterLista(chave, lista));
				log.debug("Classificado como tabela: '{}' ({} linhas)", chave, lista.size());

			}
			else {
				// qualquer outro tipo → campo estático
				campos.put(chave, valor != null ? valor.toString() : "");
				log.debug("Classificado como campo: '{}' = '{}'", chave, valor);
			}
		}

		return new Dados(campos, tabelas, imagens);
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
	private List<Map<String, String>> converterLista(String prefixo, List<?> lista) {
		if (lista.isEmpty()) {
			log.debug("Tabela '{}' vazia — linha em branco.", prefixo);
			return List.of(Map.of()); // o DocxTemplateProcessor extrai as chaves do template
		}

		// Descobrir atributos a partir do primeiro objecto
		List<String> atributos = descobrirAtributos(lista.get(0));

		List<Map<String, String>> linhasMapeadas = new ArrayList<>();
		for (Object objeto : lista) {
			linhasMapeadas.add(mapearObjeto(objeto, prefixo, atributos));
		}
		return linhasMapeadas;
	}

	/**
	 * Descobre os atributos de um objecto para usar como colunas da tabela.
	 *
	 * Para Map<String, ?>: usa as chaves do mapa.
	 * Para POJO: usa os campos declarados (mantém a ordem de declaração),
	 *            atravessando a hierarquia de classes (excluindo Object).
	 */
	private List<String> descobrirAtributos(Object objeto) {
		if (objeto instanceof Map<?, ?> mapa) {
			return mapa.keySet().stream().map(Object::toString).toList();
		}

		List<String> atributos = new ArrayList<>();
		Class<?> classe = objeto.getClass();

		// Atravessar hierarquia de classes (excluir Object)
		List<Class<?>> hierarquia = new ArrayList<>();
		while (classe != null && classe != Object.class) {
			hierarquia.add(0, classe); // superclasse primeiro → preserva ordem lógica
			classe = classe.getSuperclass();
		}

		for (Class<?> c : hierarquia) {
			for (Field campo : c.getDeclaredFields()) {
				// Ignorar campos sintéticos (gerados pelo compilador) e estáticos
				if (!campo.isSynthetic() && !java.lang.reflect.Modifier.isStatic(campo.getModifiers())) {
					atributos.add(campo.getName());
				}
			}
		}

		return atributos;
	}

	/**
	 * Mapeia um objecto para { "prefixo.atributo" → "valor" }.
	 * Lê cada atributo via getter ou acesso directo ao campo.
	 */
	private Map<String, String> mapearObjeto(Object objeto, String prefixo, List<String> atributos) {
		Map<String, String> linha = new LinkedHashMap<>();
		for (String atributo : atributos) {
			linha.put(atributo, lerValor(objeto, atributo));
		}
		return linha;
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
	private String lerValor(Object objeto, String atributo) {
		if (objeto == null)
			return "";

		// 1. Map
		if (objeto instanceof Map<?, ?> mapa) {
			Object val = mapa.get(atributo);
			return val != null ? val.toString() : "";
		}

		Class<?> classe = objeto.getClass();

		// 2. Getter convencional → getAtributo()
		try {
			Method getter = classe.getMethod("get" + capitalize(atributo));
			Object val = getter.invoke(objeto);
			return val != null ? val.toString() : "";
		}
		catch (NoSuchMethodException ignored) {
		}
		catch (Exception e) {
			log.warn("Erro no getter '{}': {}", atributo, e.getMessage());
		}

		// 3. Getter booleano → isAtributo()
		try {
			Method getter = classe.getMethod("is" + capitalize(atributo));
			Object val = getter.invoke(objeto);
			return val != null ? val.toString() : "";
		}
		catch (NoSuchMethodException ignored) {
		}
		catch (Exception e) {
			log.warn("Erro no is-getter '{}': {}", atributo, e.getMessage());
		}

		// 4. Acesso directo ao campo (atravessa hierarquia)
		Field campo = encontrarCampo(classe, atributo);
		if (campo != null) {
			try {
				campo.setAccessible(true);
				Object val = campo.get(objeto);
				return val != null ? val.toString() : "";
			}
			catch (Exception e) {
				log.warn("Erro ao aceder campo '{}': {}", atributo, e.getMessage());
			}
		}

		log.warn("Atributo '{}' não encontrado em '{}'.", atributo, classe.getSimpleName());
		return "";
	}

	private Field encontrarCampo(Class<?> classe, String nome) {
		Class<?> c = classe;
		while (c != null && c != Object.class) {
			try {return c.getDeclaredField(nome);}
			catch (NoSuchFieldException ignored) {c = c.getSuperclass();}
		}
		return null;
	}

	private String capitalize(String s) {
		if (s == null || s.isEmpty())
			return s;
		return Character.toUpperCase(s.charAt(0)) + s.substring(1);
	}

	// ── Estruturas internas ───────────────────────────────────────────────────

	private record Dados(Map<String, String> campos, Map<String, List<Map<String, String>>> tabelas, Map<String, byte[]> imagens) {}

	public record Resultado(byte[] docx, byte[] pdf) {

		public boolean temPdf() {return pdf != null;}
	}
}
