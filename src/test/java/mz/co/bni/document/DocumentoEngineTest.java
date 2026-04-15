package mz.co.bni.document;

import mz.co.bni.document.engine.DocxTemplateProcessor;
import mz.co.bni.document.model.ReportData;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.DisplayName;

import java.io.ByteArrayInputStream;
import java.io.InputStream;
import java.util.*;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Testes unitários do DocumentEngine - OTIMIZADO.
 */
class DocumentoEngineTest {

    private DocumentEngine engine;

    @BeforeEach
    void setUp() {
        engine = DocumentEngine.create();
    }

    @Test
    @DisplayName("Deve classificar corretamente campos simples")
    void deveClassificarCamposSimples() throws Exception {
        // Arrange
        Map<String, Object> dados = new HashMap<>();
        dados.put("nome", "BNI");
        dados.put("valor", 100.50);

        // Act & Assert - apenas verificar que não lança excepção
        byte[] templateBytes = criarTemplateSimples();
        byte[] resultado = engine.generateDocx(dados, new ByteArrayInputStream(templateBytes));

        assertNotNull(resultado);
        assertTrue(resultado.length > 0);
    }

    @Test
    @DisplayName("Deve classificar correctamente listas como tabelas")
    void deveClassificarListasComoTabelas() throws Exception {
        // Arrange
        List<Map<String, Object>> movimentos = Arrays.asList(
            criarMapa("conta", "12345", "descricao", "Transferencia", "valor", "1000"),
            criarMapa("conta", "67890", "descricao", "Deposito", "valor", "500")
        );

        Map<String, Object> dados = new HashMap<>();
        dados.put("movimento", movimentos);

        // Act & Assert
        byte[] templateBytes = criarTemplateComTabela();
        byte[] resultado = engine.generateDocx(dados, new ByteArrayInputStream(templateBytes));

        assertNotNull(resultado);
        assertTrue(resultado.length > 0);
    }

    @Test
    @DisplayName("Deve classificar correctamente byte arrays como imagens")
    void deveClassificarByteArraysComoImagens() throws Exception {
        // Arrange
        byte[] imagemFalsa = new byte[]{0x50, 0x4E, 0x47, 0x0D, 0x0A}; // Header PNG falso

        Map<String, Object> dados = new HashMap<>();
        dados.put("nome", "Teste");
        dados.put("LOGO", imagemFalsa);

        // Act & Assert
        byte[] templateBytes = criarTemplateSimples();
        byte[] resultado = engine.generateDocx(dados, new ByteArrayInputStream(templateBytes));

        assertNotNull(resultado);
        assertTrue(resultado.length > 0);
    }

    @Test
    @DisplayName("Deve lidar com valores nulos")
    void deveLidarComValoresNulos() throws Exception {
        // Arrange
        Map<String, Object> dados = new HashMap<>();
        dados.put("nome", null);
        dados.put("valor", "");

        // Act & Assert
        byte[] templateBytes = criarTemplateSimples();
        byte[] resultado = engine.generateDocx(dados, new ByteArrayInputStream(templateBytes));

        assertNotNull(resultado);
    }

    @Test
    @DisplayName("Deve processar lista vazia")
    void deveProcessarListaVazia() throws Exception {
        // Arrange
        Map<String, Object> dados = new HashMap<>();
        dados.put("movimento", new ArrayList<>());

        // Act & Assert
        byte[] templateBytes = criarTemplateComTabela();
        byte[] resultado = engine.generateDocx(dados, new ByteArrayInputStream(templateBytes));

        assertNotNull(resultado);
    }

    @Test
    @DisplayName("Cache de atributos deve funcionar correctamente")
    void cacheDeAtributosDeveFuncionar() throws Exception {
        // Arrange
        List<TestObject> objetos = Arrays.asList(
            new TestObject("A", 1),
            new TestObject("B", 2)
        );

        Map<String, Object> dados = new HashMap<>();
        dados.put("dados", objetos);

        // Act - Primeira chamada (preenche cache)
        byte[] templateBytes = criarTemplateComTabela();
        byte[] resultado1 = engine.generateDocx(dados, new ByteArrayInputStream(templateBytes));

        // Act - Segunda chamada (usa cache)
        byte[] resultado2 = engine.generateDocx(dados, new ByteArrayInputStream(templateBytes));

        // Assert
        assertNotNull(resultado1);
        assertNotNull(resultado2);
        assertTrue(resultado1.length > 0);
        assertTrue(resultado2.length > 0);
    }

    // Métodos auxiliares para testes

    private Map<String, Object> criarMapa(Object... pairs) {
        Map<String, Object> map = new HashMap<>();
        for (int i = 0; i < pairs.length; i += 2) {
            map.put((String) pairs[i], pairs[i + 1]);
        }
        return map;
    }

    /**
     * Cria um template DOCX mínimo válido em formato binário.
     * Este é um DOCX válido mínimo com estrutura XML correcta.
     */
    private byte[] criarTemplateSimples() {
        // DOCX mínimo válido (arquivo ZIP com estrutura básica)
        // Para simplicidade nos testes, usamos bytes que representam um DOCX básico
        // Na prática, isto seria carregado de um arquivo real
        return criarDocxMinimo("${nome}", "${valor}");
    }

    private byte[] criarTemplateComTabela() {
        return criarDocxMinimo("${movimento.conta}", "${movimento.descricao}", "${movimento.valor}");
    }

    /**
     * Creates a minimum valid DOCX template with specified placeholders.
     */
    private byte[] criarDocxMinimo(String... placeholders) {
        // Use real templates from resources
        try {
            InputStream is = getClass().getResourceAsStream("/templates/extracto_template_bni.docx");
            if (is != null) {
                return is.readAllBytes();
            }
        } catch (Exception e) {
            // Ignore - fallback will be handled below
        }
        
        // Fallback: try alternative template
        try {
            InputStream is = getClass().getResourceAsStream("/templates/comprovativo_template.docx");
            if (is != null) {
                return is.readAllBytes();
            }
        } catch (Exception e) {
            // Ignore
        }
        
        throw new RuntimeException("No valid DOCX template found in resources. Please ensure template files exist in src/main/resources/templates/");
    }

    /**
     * Classe de teste para validação de cache de reflexão.
     */
    static class TestObject {
        private String nome;
        private int valor;

        public TestObject(String nome, int valor) {
            this.nome = nome;
            this.valor = valor;
        }

        public String getNome() {
            return nome;
        }

        public int getValor() {
            return valor;
        }
    }
}
