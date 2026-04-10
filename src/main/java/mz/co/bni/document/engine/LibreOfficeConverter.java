package mz.co.bni.document.engine;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.concurrent.TimeUnit;

/**
 * Converte DOCX → PDF chamando o executável soffice directamente como processo.
 *
 * Não usa JODConverter — funciona com qualquer instalação ou versão portable.
 *
 * ── Caminhos típicos ──────────────────────────────────────────────────────────
 *
 * Windows instalado:
 *   C:\Program Files\LibreOffice\program\soffice.exe
 *
 * Windows portable (PortableApps):
 *   C:\Tools\LibreOfficePortable\App\libreoffice\program\soffice.exe
 *
 * Linux instalado:
 *   /usr/bin/soffice
 *   /usr/lib/libreoffice/program/soffice
 *
 * Linux portable (extraído em /opt):
 *   /opt/libreoffice/program/soffice
 *
 * ── Uso ───────────────────────────────────────────────────────────────────────
 *   LibreOfficeConverter lo = new LibreOfficeConverter("C:\\...\\soffice.exe");
 *   byte[] pdf = lo.converter(docxBytes);
 */
public class LibreOfficeConverter {

    private static final Logger log = LoggerFactory.getLogger(LibreOfficeConverter.class);

    private static final int TIMEOUT_SEGUNDOS = 60;

    private final String sofficeExe;

    public LibreOfficeConverter(String sofficeExe) {
        this.sofficeExe = sofficeExe;
        log.info("LibreOfficeConverter configurado — soffice='{}'", sofficeExe);
    }

    /**
     * Converte bytes DOCX em bytes PDF.
     *
     * @param docxBytes conteúdo do .docx
     * @return conteúdo do .pdf gerado
     */
    public byte[] converter(byte[] docxBytes) throws Exception {
        // Ficheiros temporários num directório isolado por conversão
        // (o soffice não aceita múltiplas conversões no mesmo directório em paralelo)
        Path tmpDir  = Files.createTempDirectory("bni_lo_");
        Path tmpDocx = tmpDir.resolve("documento.docx");
        Path tmpPdf  = tmpDir.resolve("documento.pdf");

        try {
            Files.write(tmpDocx, docxBytes);
            log.debug("DOCX temporário: {}", tmpDocx);

            executarSoffice(tmpDocx, tmpDir);

            if (!Files.exists(tmpPdf)) {
                throw new RuntimeException(
                        "LibreOffice não gerou o PDF esperado em: " + tmpPdf);
            }

            byte[] pdf = Files.readAllBytes(tmpPdf);
            log.debug("PDF gerado com sucesso: {} bytes", pdf.length);
            return pdf;

        } finally {
            // Limpar ficheiros temporários
            Files.deleteIfExists(tmpPdf);
            Files.deleteIfExists(tmpDocx);
            Files.deleteIfExists(tmpDir);
        }
    }

    // ── Execução do processo ──────────────────────────────────────────────────

    private void executarSoffice(Path docx, Path outDir) throws Exception {
        ProcessBuilder pb = new ProcessBuilder(
                sofficeExe,
                "--headless",           // sem interface gráfica
                "--norestore",          // não restaurar sessões anteriores
                "--nofirststartwizard", // ignorar wizard de primeiro arranque
                "--convert-to", "pdf",  // formato de saída
                "--outdir", outDir.toAbsolutePath().toString(),
                docx.toAbsolutePath().toString()
        );

        // Redirecionar stdout + stderr para captura em caso de erro
        pb.redirectErrorStream(true);

        log.debug("A executar: {}", String.join(" ", pb.command()));

        Process processo = pb.start();
        String  saida    = new String(processo.getInputStream().readAllBytes());

        boolean terminou = processo.waitFor(TIMEOUT_SEGUNDOS, TimeUnit.SECONDS);

        if (!terminou) {
            processo.destroyForcibly();
            throw new RuntimeException(
                    "LibreOffice excedeu o timeout de " + TIMEOUT_SEGUNDOS + "s");
        }

        int exitCode = processo.exitValue();
        log.debug("soffice saiu com código {} — saída: {}", exitCode, saida.trim());

        if (exitCode != 0) {
            throw new RuntimeException(
                    "LibreOffice falhou (exit=" + exitCode + "):\n" + saida);
        }
    }
}
