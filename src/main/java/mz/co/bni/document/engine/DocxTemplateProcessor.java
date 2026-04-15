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

/**
 * Motor genérico de processamento de templates DOCX.
 *
 * Capacidades:
 *   - Fusão de runs fragmentados pelo Word antes da substituição
 *   - Substituição de ${placeholder} em todo o documento e rodapé
 *   - Tabelas de tamanho variável: detecta linha-modelo, replica N vezes
 *   - Substituição de imagens por altText (logo, assinaturas)
 *
 * ── Problema dos runs fragmentados ───────────────────────────────────────────
 * Quando a equipa de design edita o template no Word, os placeholders ficam
 * divididos em múltiplos runs com formatação idêntica:
 *
 *   Antes (template original):
 *     <w:r><w:t>${nomeCliente}</w:t></w:r>
 *
 *   Depois (editado no Word):
 *     <w:r><w:t>${nome</w:t></w:r>
 *     <w:r><w:t>Cli</w:t></w:r>
 *     <w:r><w:t>ente}</w:t></w:r>
 *
 * A fusão de runs resolve isto antes de qualquer substituição.
 */
public class DocxTemplateProcessor {

	private static final Logger log = LoggerFactory.getLogger(DocxTemplateProcessor.class);

	private static final String PH_INICIO = "${";
	private static final String PH_FIM = "}";

	// ─────────────────────────────────────────────────────────────────────────
	// API Pública
	// ─────────────────────────────────────────────────────────────────────────

	public byte[] processar(InputStream templateStream, Map<String, String> campos, Map<String, List<Object>> tabelasVariaveis) throws Exception {
		return processar(templateStream, campos, tabelasVariaveis, new HashMap<>());
	}

	public byte[] processar(InputStream templateStream, Map<String, String> campos, Map<String, List<Object>> tabelasVariaveis,
			Map<String, byte[]> imagens) throws Exception {

		log.info("Processando template — {} campos, {} tabelas, {} imagens", campos.size(), tabelasVariaveis.size(), imagens.size());

		WordprocessingMLPackage pkg = WordprocessingMLPackage.load(templateStream);
		MainDocumentPart doc = pkg.getMainDocumentPart();

		// 1. Fundir runs fragmentados em todo o documento (corpo + rodapé)
		//    Deve ser o PRIMEIRO passo — antes de qualquer substituição
		fundirRunsFragmentados(doc);
		fundirRunsFragmentadosNoRodape(pkg);

		// 2. Tabelas variáveis
		for (Map.Entry<String, List<Object>> e : tabelasVariaveis.entrySet()) {
			processarTabelaVariavel(doc, e.getKey(), e.getValue());
		}

		// 3. Campos de texto no corpo
		substituirEmNos(doc.getJAXBNodesViaXPath("//w:t", false), campos);

		// 4. Campos de texto no rodapé
		substituirNoRodape(pkg, campos);

		// 5. Imagens
		if (!imagens.isEmpty()) {
			ImageReplacer.substituir(pkg, imagens);
		}

		ByteArrayOutputStream out = new ByteArrayOutputStream();

		pkg.save(out);
		log.info("Template processado — {} bytes", out.size());
		return out.toByteArray();
	}

	// ─────────────────────────────────────────────────────────────────────────
	// Fusão de Runs Fragmentados
	// ─────────────────────────────────────────────────────────────────────────

	/**
	 * Percorre todos os parágrafos do documento e funde runs consecutivos
	 * que em conjunto formam um placeholder ${...}.
	 *
	 * Algoritmo:
	 *  1. Para cada parágrafo, concatenar o texto de todos os runs → string total
	 *  2. Se a string total contém ${...}, percorrer os runs e fusionar os que
	 *     fazem parte de um placeholder incompleto no run anterior
	 *  3. Manter a formatação (RPr) do primeiro run do grupo
	 */
	private void fundirRunsFragmentados(MainDocumentPart doc) throws JAXBException, XPathBinderAssociationIsPartialException {
		List<Object> paragrafos = doc.getJAXBNodesViaXPath("//w:p", false);
		int total = 0;
		for (Object parObj : paragrafos) {
			P p = desempacotar(parObj, P.class);
			if (p != null)
				total += fundirRunsNoParagrafo(p);
		}
		if (total > 0)
			log.debug("Runs fundidos no corpo: {}", total);
	}

	private void fundirRunsFragmentadosNoRodape(WordprocessingMLPackage pkg) {
		try {
			for (Relationship r : pkg.getMainDocumentPart().getRelationshipsPart().getRelationships().getRelationship()) {
				if (!r.getType().contains("footer"))
					continue;
				FooterPart footer = (FooterPart) pkg.getParts().get(new PartName("/" + r.getTarget()));
				if (footer == null)
					continue;
				List<Object> paragrafos = footer.getJAXBNodesViaXPath("//w:p", false);
				for (Object parObj : paragrafos) {
					P p = desempacotar(parObj, P.class);
					if (p != null)
						fundirRunsNoParagrafo(p);
				}
			}
		}
		catch (Exception e) {
			log.warn("Erro ao fundir runs no rodapé: {}", e.getMessage());
		}
	}

	/**
	 * Funde runs fragmentados num único parágrafo.
	 * Devolve o número de fusões realizadas.
	 */
	private int fundirRunsNoParagrafo(P paragrafo) {
		List<Object> conteudo = paragrafo.getContent();

		// Verificar se há algum placeholder potencialmente fragmentado
		String textoTotal = extrairTextoParagrafo(conteudo);
		if (!textoTotal.contains("$"))
			return 0;

		int fusoes = 0;
		boolean alterado = true;

		while (alterado) {
			alterado = false;

			List<R> runs = new ArrayList<>();
			List<Integer> indices = new ArrayList<>();

			// Recolher todos os runs e os seus índices no conteúdo do parágrafo
			for (int i = 0; i < conteudo.size(); i++) {
				R r = desempacotar(conteudo.get(i), R.class);
				if (r != null) {
					runs.add(r);
					indices.add(i);
				}
			}

			// Procurar par de runs consecutivos que precisam de fusão
			for (int i = 0; i < runs.size() - 1; i++) {
				String textoActual = extrairTextoRun(runs.get(i));
				String textoSeguinte = extrairTextoRun(runs.get(i + 1));
				String combinado = textoActual + textoSeguinte;

				boolean precisaFundir =
						// Caso 1: "${" aberto sem "}" → placeholder incompleto
						(textoActual.contains(PH_INICIO) && !textoActual.contains(PH_FIM)) ||
								// Caso 2: "$" no fim do run actual e "{" no início do seguinte
								(textoActual.endsWith("$") && textoSeguinte.startsWith("{")) ||
								// Caso 3: "$" isolado e o seguinte começa com "{"
								(textoActual.equals("$") && textoSeguinte.contains("{")) ||
								// Caso 4: combinação dos dois fecha um placeholder
								(!combinado.contains(PH_INICIO)
										? false
										: combinado.indexOf(PH_FIM, combinado.indexOf(PH_INICIO)) > 0 && !textoActual.contains(PH_INICIO));

				if (precisaFundir) {
					fundirDoisRuns(runs.get(i), runs.get(i + 1), conteudo, indices.get(i + 1));
					alterado = true;
					fusoes++;
					break; // recomeçar após cada fusão
				}
			}
		}

		return fusoes;
	}

	/**
	 * Funde runSeguinte em runActual: concatena o texto e remove runSeguinte da lista.
	 * Mantém a formatação (RPr) do runActual.
	 */
	private void fundirDoisRuns(R runActual, R runSeguinte, List<Object> conteudo, int idxSeguinte) {
		// Encontrar o nó Text no runActual
		Text textoActual = null;
		for (Object c : runActual.getContent()) {
			Text t = desempacotar(c, Text.class);
			if (t != null) {
				textoActual = t;
				break;
			}
		}

		// Texto do runSeguinte
		String textoExtra = extrairTextoRun(runSeguinte);

		if (textoActual != null) {
			String novoTexto = textoActual.getValue() + textoExtra;
			textoActual.setValue(novoTexto);
			// Garantir preserve de espaços
			textoActual.setSpace("preserve");
		}
		else {
			// runActual sem Text — adicionar novo
			Text novoTexto = new Text();
			novoTexto.setValue(extrairTextoRun(runActual) + textoExtra);
			novoTexto.setSpace("preserve");
			runActual.getContent().add(novoTexto);
		}

		// Remover o runSeguinte
		conteudo.remove(idxSeguinte);
	}

	// ─────────────────────────────────────────────────────────────────────────
	// Tabelas Variáveis
	// ─────────────────────────────────────────────────────────────────────────

	private void processarTabelaVariavel(MainDocumentPart doc, String prefixo, List<Object> objectos) {
		String marcador = PH_INICIO + prefixo + ".";

		for (Object elem : doc.getContent()) {
			Tbl tabela = desempacotar(elem, Tbl.class);
			if (tabela == null)
				continue;

			List<Object> rows = tabela.getContent();
			int idxModelo = -1;
			Tr linhaModelo = null;

			for (int i = 0; i < rows.size(); i++) {
				Tr tr = desempacotar(rows.get(i), Tr.class);
				if (tr != null && contemTexto(tr, marcador)) {
					linhaModelo = tr;
					idxModelo = i;
					break;
				}
			}

			if (linhaModelo == null)
				continue;

			// Colunas extraídas dos placeholders da linha-modelo do template
			List<String> colunas = extrairColunas(linhaModelo, prefixo);
			List<Tr> geradas = new ArrayList<>();
			if (objectos.isEmpty()) {
				Tr clone = clonar(linhaModelo);
				Map<String, String> vazios = new LinkedHashMap<>();
				for (String c : colunas)
					vazios.put(prefixo + "." + c, "");
				percorrerTextos(clone, vazios);
				geradas.add(clone);
			}
			else {
				for (Object obj : objectos) {
					Tr clone = clonar(linhaModelo);
					fundirRunsNaLinha(clone);
					Map<String, String> mapeados = new LinkedHashMap<>();
					for (String col : colunas)
						mapeados.put(prefixo + "." + col, lerValor(obj, col));
					percorrerTextos(clone, mapeados);
					geradas.add(clone);
				}
			}

			rows.remove(idxModelo);
			rows.addAll(idxModelo, geradas);
			return;
		}

	}

	/**
	 * Lê o valor de um atributo do objecto.
	 * Tenta: Map → getter → is-getter → campo directo.
	 */
	private String lerValor(Object obj, String coluna) {
		if (obj == null)
			return "";

		if (obj instanceof Map<?, ?>) {
			Map mapa = (Map) obj;
			Object val = mapa.get(coluna);
			return val != null ? val.toString() : "";
		}

		Class<?> cls = obj.getClass();

		try {
			Method g = cls.getMethod("get" + capitalize(coluna));
			Object val = g.invoke(obj);
			return val != null ? val.toString() : "";
		}
		catch (NoSuchMethodException ignored) {
		}
		catch (Exception e) {log.warn("getter '{}': {}", coluna, e.getMessage());}

		try {
			Method g = cls.getMethod("is" + capitalize(coluna));
			Object val = g.invoke(obj);
			return val != null ? val.toString() : "";
		}
		catch (NoSuchMethodException ignored) {
		}
		catch (Exception e) {log.warn("is-getter '{}': {}", coluna, e.getMessage());}

		Field campo = encontrarCampo(cls, coluna);
		if (campo != null) {
			try {
				campo.setAccessible(true);
				Object val = campo.get(obj);
				return val != null ? val.toString() : "";
			}
			catch (Exception e) {log.warn("campo '{}': {}", coluna, e.getMessage());}
		}

		log.warn("Atributo '{}' não encontrado em '{}'.", coluna, cls.getSimpleName());
		return "";
	}

	private String capitalize(String s) {
		return (s == null || s.isEmpty()) ? s : Character.toUpperCase(s.charAt(0)) + s.substring(1);
	}

	private Field encontrarCampo(Class<?> cls, String nome) {
		while (cls != null && cls != Object.class) {
			try {return cls.getDeclaredField(nome);}
			catch (NoSuchFieldException ignored) {cls = cls.getSuperclass();}
		}
		return null;
	}

	private void fundirRunsNaLinha(Tr linha) {
		for (Object co : linha.getContent()) {
			Tc c = desempacotar(co, Tc.class);
			if (c == null)
				continue;
			for (Object po : c.getContent()) {
				P p = desempacotar(po, P.class);
				if (p != null)
					fundirRunsNoParagrafo(p);
			}
		}
	}

	/**
	 * Extrai os nomes das colunas a partir dos placeholders ${prefixo.coluna}
	 * presentes na linha-modelo, pela ordem de aparição.
	 */
	private List<String> extrairColunas(Tr linhaModelo, String prefixo) {
		String marcador = PH_INICIO + prefixo + ".";
		List<String> colunas = new ArrayList<>();

		for (Object celulaObj : linhaModelo.getContent()) {
			Tc celula = desempacotar(celulaObj, Tc.class);
			if (celula == null)
				continue;
			for (Object parObj : celula.getContent()) {
				P p = desempacotar(parObj, P.class);
				if (p == null)
					continue;
				String texto = extrairTextoParagrafo(p.getContent());
				int pos = 0;
				while (pos < texto.length()) {
					int ini = texto.indexOf(marcador, pos);
					if (ini == -1)
						break;
					int fim = texto.indexOf(PH_FIM, ini + marcador.length());
					if (fim == -1)
						break;
					String coluna = texto.substring(ini + marcador.length(), fim);
					if (!colunas.contains(coluna))
						colunas.add(coluna);
					pos = fim + 1;
				}
			}
		}
		return colunas;
	}

	private Tr clonar(Tr original) {
		try {
			return (Tr) XmlUtils.deepCopy(original);
		}
		catch (Exception e) {
			throw new RuntimeException("Falha ao clonar linha de tabela", e);
		}
	}

	private void substituirNaLinha(Tr linha, Map<String, String> dados, String prefixo) {
		Map<String, String> mapeados = new LinkedHashMap<>();
		dados.forEach((k, v) -> mapeados.put(prefixo + "." + k, v));
		// Fundir runs fragmentados na linha clonada também
		for (Object celulaObj : linha.getContent()) {
			Tc celula = desempacotar(celulaObj, Tc.class);
			if (celula == null)
				continue;
			for (Object parObj : celula.getContent()) {
				P p = desempacotar(parObj, P.class);
				if (p != null)
					fundirRunsNoParagrafo(p);
			}
		}
		percorrerTextos(linha, mapeados);
	}

	// ─────────────────────────────────────────────────────────────────────────
	// Substituição de Texto
	// ─────────────────────────────────────────────────────────────────────────

	private void substituirEmNos(List<Object> nos, Map<String, String> dados) {
		for (Object no : nos) {
			Text t = desempacotar(no, Text.class);
			if (t == null && no instanceof Text)
				t = (Text) no;
			if (t != null && t.getValue() != null && t.getValue().contains(PH_INICIO)) {
				t.setValue(substituirNaString(t.getValue(), dados));
			}
		}
	}

	private void substituirNoRodape(WordprocessingMLPackage pkg, Map<String, String> campos) {
		try {
			for (Relationship r : pkg.getMainDocumentPart().getRelationshipsPart().getRelationships().getRelationship()) {
				if (!r.getType().contains("footer"))
					continue;
				try {
					FooterPart footer = (FooterPart) pkg.getParts().get(new PartName("/" + r.getTarget()));
					if (footer != null) {
						substituirEmNos(footer.getJAXBNodesViaXPath("//w:t", false), campos);
					}
				}
				catch (Exception ex) {
					log.warn("Rodapé ignorado: {}", ex.getMessage());
				}
			}
		}
		catch (Exception e) {
			log.warn("Erro ao processar rodapés: {}", e.getMessage());
		}
	}

	private void percorrerTextos(Tr linha, Map<String, String> dados) {
		for (Object celulaObj : linha.getContent()) {
			Tc celula = desempacotar(celulaObj, Tc.class);
			if (celula == null)
				continue;
			for (Object parObj : celula.getContent()) {
				P paragrafo = desempacotar(parObj, P.class);
				if (paragrafo == null)
					continue;
				for (Object runObj : paragrafo.getContent()) {
					R run = desempacotar(runObj, R.class);
					if (run == null)
						continue;
					for (Object conteudo : run.getContent()) {
						Text t = desempacotar(conteudo, Text.class);
						if (t != null && t.getValue() != null && t.getValue().contains(PH_INICIO)) {
							t.setValue(substituirNaString(t.getValue(), dados));
						}
					}
				}
			}
		}
	}

	private String substituirNaString(String texto, Map<String, String> dados) {
		for (Map.Entry<String, String> entry : dados.entrySet()) {
			String ph = PH_INICIO + entry.getKey() + PH_FIM;
			String val = entry.getValue() != null ? entry.getValue() : "";
			texto = texto.replace(ph, val);
		}
		return texto;
	}

	// ─────────────────────────────────────────────────────────────────────────
	// Utilitários
	// ─────────────────────────────────────────────────────────────────────────

	private boolean contemTexto(Tr linha, String texto) {
		for (Object celulaObj : linha.getContent()) {
			Tc celula = desempacotar(celulaObj, Tc.class);
			if (celula == null)
				continue;
			for (Object parObj : celula.getContent()) {
				P paragrafo = desempacotar(parObj, P.class);
				if (paragrafo == null)
					continue;
				for (Object runObj : paragrafo.getContent()) {
					R run = desempacotar(runObj, R.class);
					if (run == null)
						continue;
					for (Object conteudo : run.getContent()) {
						Text t = desempacotar(conteudo, Text.class);
						if (t != null && t.getValue() != null && t.getValue().contains(texto))
							return true;
					}
				}
			}
		}
		return false;
	}

	private String extrairTextoRun(R run) {
		StringBuilder sb = new StringBuilder();
		for (Object c : run.getContent()) {
			Text t = desempacotar(c, Text.class);
			if (t != null && t.getValue() != null)
				sb.append(t.getValue());
		}
		return sb.toString();
	}

	/**
	 * Extrai as chaves da linha-modelo a partir dos placeholders ${prefixo.chave}
	 * e devolve um mapa com todas as chaves com valor em branco.
	 * Usado quando a lista de dados está vazia.
	 */
	private Map<String, String> extrairChavesModelo(Tr linhaModelo, String prefixo) {
		Map<String, String> linhaVazia = new LinkedHashMap<>();
		String marcador = PH_INICIO + prefixo + ".";   // ← aspas no ponto

		for (Object celulaObj : linhaModelo.getContent()) {
			Tc celula = desempacotar(celulaObj, Tc.class);
			if (celula == null)
				continue;
			for (Object parObj : celula.getContent()) {
				P p = desempacotar(parObj, P.class);
				if (p == null)
					continue;
				for (Object runObj : p.getContent()) {
					R run = desempacotar(runObj, R.class);
					if (run == null)
						continue;
					String textoRun = extrairTextoRun(run);
					if (textoRun.contains(marcador)) {
						int inicio = textoRun.indexOf(marcador) + marcador.length();
						int fim = textoRun.indexOf(PH_FIM, inicio);
						if (fim > inicio) {
							String chave = textoRun.substring(inicio, fim);
							linhaVazia.put(chave, "");
						}
					}
				}
			}
		}
		return linhaVazia;
	}

	private String extrairTextoParagrafo(List<Object> conteudo) {
		StringBuilder sb = new StringBuilder();
		for (Object obj : conteudo) {
			R run = desempacotar(obj, R.class);
			if (run != null)
				sb.append(extrairTextoRun(run));
		}
		return sb.toString();
	}

	@SuppressWarnings("unchecked")
	private <T> T desempacotar(Object obj, Class<T> tipo) {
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
