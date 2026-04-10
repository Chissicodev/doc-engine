package mz.co.bni.document.config;

import mz.co.bni.document.engine.LibreOfficeConverter;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.Optional;

/**
 * Configuração centralizada do Document Engine.
 * 
 * Centraliza todas as configurações do motor de documentos:
 *   - Caminho do LibreOffice para conversão PDF
 *   - Chave de encriptação de templates
 *   - Directórios temporários
 * 
 * ── Configuração via Variáveis de Ambiente ─────────────────────────────────────
 * 
 *   LIBRE_OFFICE_HOME: caminho do soffice.exe
 *     Windows: C:\Program Files\LibreOffice\program\soffice.exe
 *     Linux:   /usr/bin/soffice
 *   
 *   TEMPLATE_KEY: chave AES-256 em Base64 para desencriptar templates
 * 
 * ── Uso ───────────────────────────────────────────────────────────────────────
 * 
 *   // Obter configuração padrão (variáveis de ambiente)
 *   DocumentEngineConfig config = DocumentEngineConfig.carregar();
 * 
 *   // Ou criar manualmente
 *   DocumentEngineConfig config = DocumentEngineConfig.builder()
 *       .libreOfficePath("/usr/bin/soffice")
 *       .templateKey("chave-base64...")
 *       .build();
 */
public class DocumentEngineConfig {

    private static final Logger log = LoggerFactory.getLogger(DocumentEngineConfig.class);

    private final String libreOfficePath;
    private final String templateKey;
    private final String tempDirPrefix;
    private final int pdfTimeoutSeconds;

    private DocumentEngineConfig(Builder builder) {
        this.libreOfficePath = builder.libreOfficePath;
        this.templateKey = builder.templateKey;
        this.tempDirPrefix = Optional.ofNullable(builder.tempDirPrefix).orElse("bni_doc_");
        this.pdfTimeoutSeconds = builder.pdfTimeoutSeconds;
    }

    /**
     * Carrega configuração a partir de variáveis de ambiente.
     */
    public static DocumentEngineConfig carregar() {
        return builder().carregarAmbiente().build();
    }

    public static Builder builder() {
        return new Builder();
    }

    /**
     * Cria um conversor LibreOffice se o caminho estiver configurado.
     */
    public Optional<LibreOfficeConverter> criarLibreOfficeConverter() {
        if (libreOfficePath == null || libreOfficePath.isBlank()) {
            log.debug("LibreOffice não configurado — conversão PDF indisponível");
            return Optional.empty();
        }
        log.info("LibreOffice configurado: {}", libreOfficePath);
        return Optional.of(new LibreOfficeConverter(libreOfficePath));
    }

    // ── Getters ───────────────────────────────────────────────────────────────

    public Optional<String> getLibreOfficePath() {
        return Optional.ofNullable(libreOfficePath);
    }

    public Optional<String> getTemplateKey() {
        return Optional.ofNullable(templateKey);
    }

    public String getTempDirPrefix() {
        return tempDirPrefix;
    }

    public int getPdfTimeoutSeconds() {
        return pdfTimeoutSeconds;
    }

    // ── Builder ───────────────────────────────────────────────────────────────

    public static class Builder {

        private String libreOfficePath;
        private String templateKey;
        private String tempDirPrefix;
        private int pdfTimeoutSeconds = 60;

        /**
         * Carrega configurações das variáveis de ambiente:
         *   LIBRE_OFFICE_HOME → caminho do soffice
         *   TEMPLATE_KEY      → chave AES-256 em Base64
         */
        public Builder carregarAmbiente() {
            this.libreOfficePath = System.getenv("LIBRE_OFFICE_HOME");
            this.templateKey = System.getenv("TEMPLATE_KEY");
            return this;
        }

        public Builder libreOfficePath(String path) {
            this.libreOfficePath = path;
            return this;
        }

        public Builder templateKey(String key) {
            this.templateKey = key;
            return this;
        }

        public Builder tempDirPrefix(String prefix) {
            this.tempDirPrefix = prefix;
            return this;
        }

        public Builder pdfTimeoutSeconds(int seconds) {
            this.pdfTimeoutSeconds = seconds;
            return this;
        }

        public DocumentEngineConfig build() {
            return new DocumentEngineConfig(this);
        }
    }
}
