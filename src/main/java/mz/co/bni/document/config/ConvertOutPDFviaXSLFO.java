package mz.co.bni.document.config;

import org.apache.fop.apps.FOUserAgent;
import org.apache.fop.apps.FopFactory;
import org.apache.fop.apps.FopFactoryBuilder;
import org.docx4j.Docx4J;
import org.docx4j.convert.out.FOSettings;
import org.docx4j.convert.out.fo.renderers.FORendererApacheFOP;
import org.docx4j.fonts.FontMapper;
import org.docx4j.fonts.PhysicalFont;
import org.docx4j.fonts.PhysicalFonts;
import org.docx4j.openpackaging.packages.WordprocessingMLPackage;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.*;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Serviço de conversão de documentos DOCX para PDF utilizando XSL-FO e Apache FOP.
 * Preserva as fontes originais do documento, incluindo fontes embutidas.
 */
public class ConvertOutPDFviaXSLFO {

    private static final Logger logger = LoggerFactory.getLogger(ConvertOutPDFviaXSLFO.class);

    // Fontes comuns que devem ser registradas
    private static final List<String> COMMON_FONTS = Arrays.asList(
            "Arial", "Arial Unicode MS", "Calibri", "Cambria", "Candara",
            "Consolas", "Constantia", "Corbel", "Courier New", "Georgia",
            "Impact", "Lucida Console", "Lucida Sans Unicode", "Microsoft Sans Serif",
            "Palatino Linotype", "Segoe UI", "Tahoma", "Times New Roman",
            "Trebuchet MS", "Verdana", "Symbol", "Webdings", "Wingdings"
    );

    private final boolean saveIntermediateFO;
    private final String fontRegex;

    /**
     * Construtor padrão com configurações otimizadas para preservação de fontes.
     */
    public ConvertOutPDFviaXSLFO() {
        this(false, null);
    }

    /**
     * Construtor com configurações personalizáveis.
     *
     * @param saveIntermediateFO se true, salva o arquivo FO intermediário para debugging
     * @param fontRegex regex para filtrar fontes disponíveis (null usa todas as fontes)
     */
    public ConvertOutPDFviaXSLFO(boolean saveIntermediateFO, String fontRegex) {
        this.saveIntermediateFO = saveIntermediateFO;
        this.fontRegex = fontRegex != null ? fontRegex : ".*";
    }

    /**
     * Converte um arquivo DOCX para PDF, preservando as fontes.
     *
     * @param inputPath  caminho do arquivo DOCX de entrada
     * @param outputPath caminho do arquivo PDF de saída
     * @throws IOException se ocorrer erro na leitura/escrita de arquivos
     * @throws Exception   se ocorrer erro na conversão
     */
    public void convertDocxToPdf(Path inputPath, Path outputPath) throws Exception {
        validateInputFile(inputPath);
        logger.info("Iniciando conversão de {} para {}", inputPath, outputPath);

        // Configurar fontes disponíveis
        setupFonts();

        // Carregar pacote DOCX
        try (FileInputStream fis = new FileInputStream(inputPath.toFile())) {
            WordprocessingMLPackage wordMLPackage = WordprocessingMLPackage.load(fis);
            
            try {
                processAndConvert(wordMLPackage, outputPath, inputPath);
            } finally {
                // Limpar arquivos temporários de fontes embutidas
                cleanupEmbeddedFonts(wordMLPackage);
            }
        }

        logger.info("Conversão concluída com sucesso: {}", outputPath);
    }

    /**
     * Converte um InputStream DOCX para PDF.
     *
     * @param inputStream InputStream contendo o DOCX
     * @param outputPath  caminho do arquivo PDF de saída
     * @throws Exception se ocorrer erro na conversão
     */
    public void convertDocxToPdf(InputStream inputStream, Path outputPath) throws Exception {
        logger.info("Iniciando conversão de InputStream para {}", outputPath);

        setupFonts();

        WordprocessingMLPackage wordMLPackage = WordprocessingMLPackage.load(inputStream);
        
        try {
            processAndConvert(wordMLPackage, outputPath, null);
        } finally {
            cleanupEmbeddedFonts(wordMLPackage);
        }

        logger.info("Conversão concluída com sucesso: {}", outputPath);
    }

    /**
     * Valida se o arquivo de entrada existe.
     */
    private void validateInputFile(Path inputPath) {
        if (!Files.exists(inputPath)) {
            throw new IllegalArgumentException("Arquivo DOCX não encontrado: " + inputPath);
        }
        if (!Files.isRegularFile(inputPath)) {
            throw new IllegalArgumentException("O caminho não é um arquivo válido: " + inputPath);
        }
    }

    /**
     * Configura as fontes disponíveis para o docx4j.
     */
    private void setupFonts() {
        logger.debug("Configurando fontes com regex: {}", fontRegex);
        PhysicalFonts.setRegex(fontRegex);
        
        // Registrar fontes do sistema
        try {
            PhysicalFonts.discoverCollectorFonts();
            logger.debug("Fontes do sistema descobertas com sucesso");
        } catch (Exception e) {
            logger.warn("Erro ao descobrir fontes do sistema: {}", e.getMessage());
        }

        // Logar fontes disponíveis para debugging
        if (logger.isDebugEnabled()) {
            logger.debug("Fontes físicas disponíveis: {}", PhysicalFonts.getPhysicalFonts().keySet().size());
            for (String fontName : COMMON_FONTS) {
                PhysicalFont font = PhysicalFonts.get(fontName);
                if (font != null) {
                    logger.debug("Fonte encontrada: {} ({})", font.getName(), font.getFontFile());
                }
            }
        }
    }

    /**
     * Processa e converte o pacote WordprocessingML para PDF.
     */
    private void processAndConvert(WordprocessingMLPackage wordMLPackage, Path outputPath, Path inputPath) throws Exception {
        // Configurar mapeamento de fontes - usa mapeamento identidade para preservar fontes originais
        FontMapper fontMapper = createIdentityFontMapper();
        wordMLPackage.setFontMapper(fontMapper);
        logger.debug("Mapper de fontes configurado: IdentityMapper (mapeamento direto)");

        // Configurar FO (Formatting Objects)
        FOSettings foSettings = Docx4J.createFOSettings();
        foSettings.setWordMLPackage(wordMLPackage);

        // Salvar arquivo FO intermediário se configurado
        if (saveIntermediateFO && inputPath != null) {
            Path foPath = Paths.get(inputPath.toString() + ".fo");
            foSettings.setFoDumpFile(foPath.toFile());
            logger.debug("Arquivo FO será salvo em: {}", foPath);
        }

        // Configurar fábrica FOP com suporte a fontes
        FopFactoryBuilder fopFactoryBuilder = FORendererApacheFOP.getFopFactoryBuilder(foSettings);
        
        // Habilitar acesso a arquivos locais para fontes
        fopFactoryBuilder.setAccessExternalResources(true);
        fopFactoryBuilder.setAccessExternalFunctions(true);
        
        FopFactory fopFactory = fopFactoryBuilder.build();

        // Configurar User Agent
        FOUserAgent foUserAgent = FORendererApacheFOP.getFOUserAgent(foSettings, fopFactory);
        foUserAgent.setTitle("Documento Convertido");
        foUserAgent.setProducer("docx4j + Apache FOP");

        // Realizar conversão
        try (OutputStream os = Files.newOutputStream(outputPath)) {
            Docx4J.toFO(foSettings, os, Docx4J.FLAG_EXPORT_PREFER_XSL);
        } catch (Exception ex) {
            logger.error("Erro na conversão para PDF. Causa comum: imagens PNG corrompidas no DOCX.", ex);
            throw new RuntimeException(
                "Falha na conversão para PDF. Verifique se há imagens corrompidas no documento DOCX.", 
                ex
            );
        }
    }

    /**
     * Cria um FontMapper que preserva as fontes originais do documento.
     * Implementa o comportamento do IdentityMapper mapeando cada fonte para si mesma.
     * 
     * @return FontMapper configurado para preservar fontes originais
     */
    private FontMapper createIdentityFontMapper() {
        return new FontMapper() {
            @Override
            public String getFontName(String fontFamily, String fontWeight, String fontStyle) {
                // Retorna o próprio nome da família de fontes, preservando-a
                return fontFamily;
            }

            @Override
            public Map<String, PhysicalFont> getFontMap() {
                // Retorna todas as fontes físicas disponíveis
                Map<String, PhysicalFont> fontMap = new HashMap<>();
                for (PhysicalFont font : PhysicalFonts.getPhysicalFonts().values()) {
                    fontMap.put(font.getName(), font);
                }
                return fontMap;
            }

            @Override
            public PhysicalFont get(String fontFamily) {
                // Retorna a fonte física correspondente ao nome da família
                return PhysicalFonts.get(fontFamily);
            }
        };
    }

    /**
     * Limpa arquivos temporários de fontes embutidas.
     */
    private void cleanupEmbeddedFonts(WordprocessingMLPackage wordMLPackage) {
        try {
            if (wordMLPackage.getMainDocumentPart() != null &&
                wordMLPackage.getMainDocumentPart().getFontTablePart() != null) {
                wordMLPackage.getMainDocumentPart().getFontTablePart().deleteEmbeddedFontTempFiles();
                logger.debug("Arquivos temporários de fontes limpos com sucesso");
            }
        } catch (Exception e) {
            logger.warn("Erro ao limpar arquivos temporários de fontes: {}", e.getMessage());
        }
    }

    /**
     * Método principal para execução via linha de comando.
     * Uso: java ConvertOutPDFviaXSLFO [caminho_entrada.docx] [caminho_saida.pdf]
     */
    public static void main(String[] args) {
        try {
            String inputPath = getInputFilePath(args);
            String outputPath = getOutputFilePath(args);

            ConvertOutPDFviaXSLFO converter = new ConvertOutPDFviaXSLFO(true, null);
            converter.convertDocxToPdf(Paths.get(inputPath), Paths.get(outputPath));

            System.out.println("PDF gerado com sucesso: " + outputPath);

        } catch (IllegalArgumentException e) {
            System.err.println("Erro: " + e.getMessage());
            System.err.println("Uso: java ConvertOutPDFviaXSLFO [entrada.docx] [saida.pdf]");
            System.exit(1);
        } catch (Exception e) {
            System.err.println("Erro fatal na conversão: " + e.getMessage());
            e.printStackTrace();
            System.exit(1);
        }
    }

    private static String getInputFilePath(String[] args) {
        if (args != null && args.length > 0 && args[0] != null && !args[0].isEmpty()) {
            return args[0];
        }
        return "cenario_b_extracto.docx";
    }

    private static String getOutputFilePath(String[] args) {
        if (args != null && args.length > 1 && args[1] != null && !args[1].isEmpty()) {
            return args[1];
        }
        return "OUT_FontContent.pdf";
    }
}