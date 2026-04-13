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
 *       .data("nomeCliente",      "BNI, SA")              // → campo estático
 *       .data("dataGeracao",      "08/Abr/2026")          // → campo estático
 *       .data("movimento",        listaDeMovimentos)      // → tabela "movimento"
 *       .data("cheque",           listaDeCheques)         // → tabela "cheque"
 *       .data("IMAGE_LOGO_BANCO", logoBytes)              // → imagem
 *       .build()
 */
public class DocumentoRequest {

    private final InputStream template;
    private final Map<String, Object> data;

    private DocumentoRequest(Builder b) {
        this.template = b.template;
        this.data = Collections.unmodifiableMap(b.data);
    }

    public InputStream getTemplate() { return template; }

    public Map<String, Object> getData() { return data; }

    // ── Builder ───────────────────────────────────────────────────────────────

    public static Builder builder() { return new Builder(); }

    public static class Builder {

        private InputStream template;
        private final Map<String, Object> data = new LinkedHashMap<>();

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
        public Builder data(String key, Object value) {
            data.put(key, value);
            return this;
        }

        public DocumentoRequest build() {
            Objects.requireNonNull(template, "template é obrigatório");
            return new DocumentoRequest(this);
        }
    }
}
