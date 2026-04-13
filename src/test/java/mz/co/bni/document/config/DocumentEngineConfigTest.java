package mz.co.bni.document.config;

import mz.co.bni.document.engine.LibreOfficeConverter;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.DisplayName;

import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Testes unitários do DocumentEngineConfig.
 */
class DocumentEngineConfigTest {

    @Test
    @DisplayName("Deve carregar configuração vazia quando variáveis não definidas")
    void deveCarregarConfiguracaoVazia() {
        DocumentEngineConfig config = DocumentEngineConfig.builder().build();

        assertFalse(config.getLibreOfficePath().isPresent());
        assertFalse(config.getTemplateKey().isPresent());
        assertEquals("bni_doc_", config.getTempDirPrefix());
        assertEquals(60, config.getPdfTimeoutSeconds());
    }

    @Test
    @DisplayName("Deve configurar LibreOffice path manualmente")
    void deveConfigurarLibreOfficePathManualmente() {
        String caminho = "/usr/bin/soffice";
        
        DocumentEngineConfig config = DocumentEngineConfig.builder()
                .libreOfficePath(caminho)
                .build();

        assertEquals(Optional.of(caminho), config.getLibreOfficePath());
    }

    @Test
    @DisplayName("Deve configurar template key manualmente")
    void deveConfigurarTemplateKeyManualmente() {
        String chave = "chave-teste-base64";
        
        DocumentEngineConfig config = DocumentEngineConfig.builder()
                .templateKey(chave)
                .build();

        assertEquals(Optional.of(chave), config.getTemplateKey());
    }

    @Test
    @DisplayName("Deve personalizar prefixo do directório temporário")
    void devePersonalizarTempDirPrefix() {
        String prefixo = "meu_prefixo_";
        
        DocumentEngineConfig config = DocumentEngineConfig.builder()
                .tempDirPrefix(prefixo)
                .build();

        assertEquals(prefixo, config.getTempDirPrefix());
    }

    @Test
    @DisplayName("Deve personalizar timeout de conversão PDF")
    void devePersonalizarPdfTimeout() {
        int timeout = 120;
        
        DocumentEngineConfig config = DocumentEngineConfig.builder()
                .pdfTimeoutSeconds(timeout)
                .build();

        assertEquals(timeout, config.getPdfTimeoutSeconds());
    }

    @Test
    @DisplayName("Deve criar converter LibreOffice quando path configurado")
    void deveCriarConverterLibreOfficeQuandoPathConfigurado() {
        DocumentEngineConfig config = DocumentEngineConfig.builder()
                .libreOfficePath("/usr/bin/soffice")
                .build();

        Optional<LibreOfficeConverter> converter = config.criarLibreOfficeConverter();

        assertTrue(converter.isPresent());
    }

    @Test
    @DisplayName("Não deve criar converter LibreOffice quando path não configurado")
    void naoDeveCriarConverterLibreOfficeQuandoPathNaoConfigurado() {
        DocumentEngineConfig config = DocumentEngineConfig.builder().build();

        Optional<LibreOfficeConverter> converter = config.criarLibreOfficeConverter();

        assertFalse(converter.isPresent());
    }
}
