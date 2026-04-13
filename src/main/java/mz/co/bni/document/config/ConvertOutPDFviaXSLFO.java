//package mz.co.bni.document.config;
//
//import org.docx4j.Docx4J;
//import org.docx4j.convert.out.pdf.PdfConversion;
//import org.docx4j.fonts.IdentityPlusMapper;
//import org.docx4j.fonts.PhysicalFonts;
//import org.docx4j.fonts.Mapper;
//import org.docx4j.openpackaging.packages.WordprocessingMLPackage;
//import org.slf4j.Logger;
//import org.slf4j.LoggerFactory;
//
//import java.io.*;
//import java.nio.file.Files;
//import java.nio.file.Path;
//import java.nio.file.Paths;
//import java.util.Arrays;
//import java.util.List;
//
///**
// * Serviço de conversão de documentos DOCX para PDF utilizando a API nativa do docx4j 11.x.
// * Preserva as fontes originais do documento através do mapeamento adequado de fontes físicas.
// */
//public class ConvertOutPDFviaXSLFO {
//
//    private static final Logger logger = LoggerFactory.getLogger(ConvertOutPDFviaXSLFO.class);
//
//    // Fontes comuns para logging de diagnóstico
//    private static final List<String> COMMON_FONTS = Arrays.asList(
//            "Arial", "Arial Unicode MS", "Calibri", "Cambria", "Candara",
//            "Consolas", "Constantia", "Corbel", "Courier New", "Georgia",
//            "Impact", "Lucida Console", "Lucida Sans Unicode", "Microsoft Sans Serif",
//            "Palatino Linotype", "Segoe UI", "Tahoma", "Times New Roman",
//            "Trebuchet MS", "Verdana", "Symbol", "Webdings", "Wingdings"
//    );
//
//    private final boolean saveIntermediateFO;
//    private final String fontRegex;
//
//    /**
//     * Construtor padrão com configurações otimizadas para preservação de fontes.
//     */
//    public ConvertOutPDFviaXSLFO() {
//        this(false, null);
//    }
//
//    /**
//     * Construtor com configurações personalizáveis.
//     *
//     * @param saveIntermediateFO se true, salva o arquivo FO intermediário para debugging
//     * @param fontRegex regex para filtrar fontes disponíveis (null usa todas as fontes)
//     */
//    public ConvertOutPDFviaXSLFO(boolean saveIntermediateFO, String fontRegex) {
//        this.saveIntermediateFO = saveIntermediateFO;
//        this.fontRegex = fontRegex != null ? fontRegex : ".*";
//    }
//
//    /**
//     * Converte um arquivo DOCX para PDF, preservando as fontes.
//     *
//     * @param inputPath  caminho do arquivo DOCX de entrada
//     * @param outputPath caminho do arquivo PDF de saída
//     * @throws IOException se ocorrer erro na leitura/escrita de arquivos
//     * @throws Exception   se ocorrer erro na conversão
//     */
//    public void convertDocxToPdf(Path inputPath, Path outputPath) throws Exception {
//        validateInputFile(inputPath);
//        logger.info("Iniciando conversão de {} para {}", inputPath, outputPath);
//
//        // Configurar fontes disponíveis
//        setupFonts();
//
//        // Carregar pacote DOCX
//        try (FileInputStream fis = new FileInputStream(inputPath.toFile())) {
//            WordprocessingMLPackage wordMLPackage = WordprocessingMLPackage.load(fis);
//
//            try {
//                processAndConvert(wordMLPackage, outputPath, inputPath);
//            } finally {
//                // Limpar arquivos temporários de fontes embutidas
//                cleanupEmbeddedFonts(wordMLPackage);
//            }
//        }
//
//        logger.info("Conversão concluída com sucesso: {}", outputPath);
//    }
//
//    /**
//     * Converte um InputStream DOCX para PDF.
//     *
//     * @param inputStream InputStream contendo o DOCX
//     * @param outputPath  caminho do arquivo PDF de saída
//     * @throws Exception se ocorrer erro na conversão
//     */
//    public void convertDocxToPdf(InputStream inputStream, Path outputPath) throws Exception {
//        logger.info("Iniciando conversão de InputStream para {}", outputPath);
//
//        setupFonts();
//
//        WordprocessingMLPackage wordMLPackage = WordprocessingMLPackage.load(inputStream);
//
//        try {
//            processAndConvert(wordMLPackage, outputPath, null);
//        } finally {
//            cleanupEmbeddedFonts(wordMLPackage);
//        }
//
//        logger.info("Conversão concluída com sucesso: {}", outputPath);
//    }
//
//    /**
//     * Valida se o arquivo de entrada existe.
//     */
//    private void validateInputFile(Path inputPath) {
//        if (!Files.exists(inputPath)) {
//            throw new IllegalArgumentException("Arquivo DOCX não encontrado: " + inputPath);
//        }
//        if (!Files.isRegularFile(inputPath)) {
//            throw new IllegalArgumentException("O caminho não é um arquivo válido: " + inputPath);
//        }
//    }
//
//    /**
//     * Configura as fontes disponíveis para o docx4j.
//     */
//    private void setupFonts() {
//        logger.debug("Configurando fontes com regex: {}", fontRegex);
//
//        // Registrar fontes do sistema
//        try {
//            // Na versão 11.x, usamos discoverFonts() em vez de discoverCollectorFonts()
//            PhysicalFonts.discoverPhysicalFonts();
//            logger.debug("Fontes do sistema descobertas com sucesso");
//        } catch (Exception e) {
//            logger.warn("Erro ao descobrir fontes do sistema: {}", e.getMessage());
//        }
//
//        // Logar fontes disponíveis para debugging
//        if (logger.isDebugEnabled()) {
//            logger.debug("Fontes físicas disponíveis: {}", PhysicalFonts.getPhysicalFonts().size());
//            for (String fontName : COMMON_FONTS) {
//                if (PhysicalFonts.getPhysicalFonts().containsKey(fontName)) {
//                    logger.debug("Fonte encontrada: {}", fontName);
//                }
//            }
//        }
//    }
//
//    /**
//     * Processa e converte o pacote WordprocessingML para PDF.
//     */
//    private void processAndConvert(WordprocessingMLPackage wordMLPackage, Path outputPath, Path inputPath) throws Exception {
//        // Configurar FontMapper para preservar as fontes originais do documento
//        // Na versão 11.x, criamos um Mapper personalizado que utiliza as PhysicalFonts
//        Mapper fontMapper = new IdentityPlusMapper();
////        fontMapper.populateFontMappings(PhysicalFonts.getPhysicalFonts());
//        wordMLPackage.setFontMapper(fontMapper);
//        logger.debug("FontMapper configurado para preservação de fontes");
//
//        // Salvar arquivo FO intermediário se configurado (apenas para debugging)
//        File foDumpFile = null;
//        if (saveIntermediateFO && inputPath != null) {
//            foDumpFile = Paths.get(inputPath.toString() + ".fo").toFile();
//        }
//
//        // Realizar conversão usando PdfConversion (API recomendada para docx4j 11.x)
//        try (OutputStream os = Files.newOutputStream(outputPath)) {
//            PdfConversion conversion = new PdfConversion(wordMLPackage);
//            conversion.setOutput(os);
//
//            // Configurar arquivo de dump FO se necessário
//            if (foDumpFile != null) {
//                conversion.setFoDumpFile(foDumpFile);
//                logger.debug("Arquivo FO será salvo em: {}", foDumpFile.getAbsolutePath());
//            }
//
//            // Executar conversão
//            conversion.convert();
//
//        } catch (Exception ex) {
//            logger.error("Erro na conversão para PDF. Causa comum: imagens PNG corrompidas no DOCX.", ex);
//            throw new RuntimeException(
//                "Falha na conversão para PDF. Verifique se há imagens corrompidas no documento DOCX.",
//                ex
//            );
//        }
//    }
//
//    /**
//     * Limpa arquivos temporários de fontes embutidas.
//     */
//    private void cleanupEmbeddedFonts(WordprocessingMLPackage wordMLPackage) {
//        try {
//            if (wordMLPackage.getMainDocumentPart() != null &&
//                wordMLPackage.getMainDocumentPart().getFontTablePart() != null) {
//                wordMLPackage.getMainDocumentPart().getFontTablePart().deleteEmbeddedFontTempFiles();
//                logger.debug("Arquivos temporários de fontes limpos com sucesso");
//            }
//        } catch (Exception e) {
//            logger.warn("Erro ao limpar arquivos temporários de fontes: {}", e.getMessage());
//        }
//    }
//
//    /**
//     * Método principal para execução via linha de comando.
//     * Uso: java ConvertOutPDFviaXSLFO [caminho_entrada.docx] [caminho_saida.pdf]
//     */
//    public static void main(String[] args) {
//        try {
//            String inputPath = getInputFilePath(args);
//            String outputPath = getOutputFilePath(args);
//
//            ConvertOutPDFviaXSLFO converter = new ConvertOutPDFviaXSLFO(true, null);
//            converter.convertDocxToPdf(Paths.get(inputPath), Paths.get(outputPath));
//
//            System.out.println("PDF gerado com sucesso: " + outputPath);
//
//        } catch (IllegalArgumentException e) {
//            System.err.println("Erro: " + e.getMessage());
//            System.err.println("Uso: java ConvertOutPDFviaXSLFO [entrada.docx] [saida.pdf]");
//            System.exit(1);
//        } catch (Exception e) {
//            System.err.println("Erro fatal na conversão: " + e.getMessage());
//            e.printStackTrace();
//            System.exit(1);
//        }
//    }
//
//    private static String getInputFilePath(String[] args) {
//        if (args != null && args.length > 0 && args[0] != null && !args[0].isEmpty()) {
//            return args[0];
//        }
//        return "cenario_b_extracto.docx";
//    }
//
//    private static String getOutputFilePath(String[] args) {
//        if (args != null && args.length > 1 && args[1] != null && !args[1].isEmpty()) {
//            return args[1];
//        }
//        return "OUT_FontContent.pdf";
//    }
//}