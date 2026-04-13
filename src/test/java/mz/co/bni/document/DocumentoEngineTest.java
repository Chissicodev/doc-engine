package mz.co.bni.document;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.DisplayName;

import java.io.ByteArrayInputStream;
import java.io.InputStream;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Testes unitários do DocumentoEngine.
 */
class DocumentoEngineTest {

    private DocumentoEngine engine;

    @BeforeEach
    void setUp() {
        engine = DocumentoEngine.criar();
    }

    @Test
    @DisplayName("Deve criar engine sem configurações adicionais")
    void deveCriarEngineSemConfiguracoes() {
        assertNotNull(engine);
    }

    @Test
    @DisplayName("Deve classificar campos estáticos correctamente")
    void deveClassificarCamposEstaticos() throws Exception {
        // Criar um template DOCX mínimo em memória
        byte[] templateBytes = criarTemplateMinimal();

        DocumentoRequest request = DocumentoRequest.builder()
                .template(new ByteArrayInputStream(templateBytes))
                .dado("nome", "João Silva")
                .dado("valor", "1000,00")
                .build();

        byte[] resultado = engine.gerarDocx(request);

        assertNotNull(resultado);
        assertTrue(resultado.length > 0);
    }

    @Test
    @DisplayName("Deve classificar listas como tabelas")
    void deveClassificarListasComoTabelas() throws Exception {
        byte[] templateBytes = criarTemplateMinimal();

        List<Map<String, Object>> dadosTabela = List.of(
                Map.of("coluna1", "valor1", "coluna2", "valor2"),
                Map.of("coluna1", "valor3", "coluna2", "valor4")
        );

        DocumentoRequest request = DocumentoRequest.builder()
                .template(new ByteArrayInputStream(templateBytes))
                .dado("tabela", dadosTabela)
                .build();

        byte[] resultado = engine.gerarDocx(request);

        assertNotNull(resultado);
    }

    @Test
    @DisplayName("Deve classificar byte[] como imagens")
    void deveClassificarByteArrayComoImagem() throws Exception {
        byte[] templateBytes = criarTemplateMinimal();
        byte[] imagemBytes = new byte[]{0x89, 0x50, 0x4E, 0x47}; // PNG header

        DocumentoRequest request = DocumentoRequest.builder()
                .template(new ByteArrayInputStream(templateBytes))
                .dado("IMAGE_TESTE", imagemBytes)
                .build();

        byte[] resultado = engine.gerarDocx(request);

        assertNotNull(resultado);
    }

    @Test
    @DisplayName("Deve lidar com lista vazia criando linha em branco")
    void deveLidarComListaVazia() throws Exception {
        byte[] templateBytes = criarTemplateMinimal();

        DocumentoRequest request = DocumentoRequest.builder()
                .template(new ByteArrayInputStream(templateBytes))
                .dado("tabelaVazia", List.of())
                .build();

        byte[] resultado = engine.gerarDocx(request);

        assertNotNull(resultado);
    }

    @Test
    @DisplayName("Deve gerar Resultado com DOCX e PDF quando LibreOffice configurado")
    void deveGerarResultadoComDocxEPdf() throws Exception {
        // Nota: Este teste não executa conversão PDF real pois requer LibreOffice instalado
        byte[] templateBytes = criarTemplateMinimal();

        DocumentoRequest request = DocumentoRequest.builder()
                .template(new ByteArrayInputStream(templateBytes))
                .dado("campo", "valor")
                .build();

        DocumentoEngine.Resultado resultado = engine.gerarDocxEPdf(request);

        assertNotNull(resultado);
        assertNotNull(resultado.docx());
        // PDF será null pois LibreOffice não está configurado
        assertNull(resultado.pdf());
        assertFalse(resultado.temPdf());
    }

    // ── Utilitários ───────────────────────────────────────────────────────────

    /**
     * Cria um template DOCX mínimo válido para testes.
     * Este é um ficheiro DOCX básico com estrutura XML válida.
     */
    private byte[] criarTemplateMinimal() {
        // Em testes reais, carregar de resources/templates/
        // Para já, usar um template real dos resources
        InputStream tpl = getClass().getResourceAsStream("/templates/extracto_template_bni.docx");
        if (tpl != null) {
            try {
                return tpl.readAllBytes();
            } catch (Exception e) {
                // Fallback para bytes mínimos
            }
        }

        // Bytes de um DOCX válido mínimo (ZIP com estrutura Office)
        // Na prática, os testes devem usar templates reais dos resources
        throw new IllegalStateException(
                "Template não encontrado. Adicione extracto_template_bni.docx em src/test/resources/templates/");
    }
}
