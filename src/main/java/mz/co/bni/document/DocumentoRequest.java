package mz.co.bni.document;

import java.io.InputStream;
import java.util.*;

/**
 * Contentor de dados para preenchimento de qualquer template DOCX.
 *
 * Usa um único mapa onde o tipo do valor determina como é tratado:
 *
 *   String / Number / etc. → campo estático    ${chave} no template
 *   List<?>                → tabela variável   ${chave.atributo} no template
 *   byte[]                 → imagem            altText = chave no template
 *
 * ── Exemplo ───────────────────────────────────────────────────────────────────
 *
 *   DocumentoRequest.builder()
 *       .template(stream)
 *       .dado("nomeCliente",      "BNI, SA")              // → campo estático
 *       .dado("dataGeracao",      "08/Abr/2026")          // → campo estático
 *       .dado("movimento",        listaDeMovimentos)      // → tabela "movimento"
 *       .dado("cheque",           listaDeCheques)         // → tabela "cheque"
 *       .dado("IMAGE_LOGO_BANCO", logoBytes)              // → imagem
 *       .build()
 */
public class DocumentoRequest {

	private final InputStream template;
	private final Map<String, Object> dados;

	private DocumentoRequest(Builder b) {
		this.template = b.template;
		this.dados = Collections.unmodifiableMap(b.dados);
	}

	public InputStream getTemplate() {return template;}

	public Map<String, Object> getDados() {return dados;}

	// ── Builder ───────────────────────────────────────────────────────────────

	public static Builder builder() {return new Builder();}

	public static class Builder {

		private InputStream template;
		private final Map<String, Object> dados = new LinkedHashMap<>();

		public Builder template(InputStream template) {
			this.template = template;
			return this;
		}

		/**
		 * Adiciona um dado ao mapa.
		 *
		 * O tipo do valor determina o tratamento pelo engine:
		 *   - String / qualquer valor    → campo estático  ${chave}
		 *   - List<?>                    → tabela variável ${chave.atributo}
		 *   - byte[]                     → imagem com altText = chave
		 */
		public Builder dado(String chave, Object valor) {
			dados.put(chave, valor);
			return this;
		}

		public DocumentoRequest build() {
			Objects.requireNonNull(template, "template é obrigatório");
			return new DocumentoRequest(this);
		}
	}
}
