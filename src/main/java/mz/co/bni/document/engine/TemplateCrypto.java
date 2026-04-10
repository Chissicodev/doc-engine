package mz.co.bni.document.engine;

import javax.crypto.Cipher;
import javax.crypto.KeyGenerator;
import javax.crypto.SecretKey;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;
import java.io.ByteArrayInputStream;
import java.io.InputStream;
import java.nio.ByteBuffer;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.security.SecureRandom;
import java.util.Base64;

/**
 * Encripta e desencripta templates DOCX com AES-256-GCM.
 *
 * ── Porquê AES-256-GCM? ───────────────────────────────────────────────────────
 *  - AES-256: chave de 256 bits — indistinguível de dados aleatórios
 *  - GCM (Galois/Counter Mode): autenticado — detecta qualquer adulteração
 *    do ficheiro encriptado, mesmo que não se consiga desencriptar
 *  - IV (Initialization Vector) único por encriptação — cada ficheiro
 *    encriptado é diferente mesmo com a mesma chave e conteúdo
 *
 * ── Formato do ficheiro .docx.enc ─────────────────────────────────────────────
 *  [ 12 bytes IV ][ N bytes ciphertext + 16 bytes GCM auth tag ]
 *
 * ── Fluxo de uso ──────────────────────────────────────────────────────────────
 *  1. Equipa de design entrega o .docx aprovado
 *  2. Responsável técnico encripta:
 *       TemplateCrypto.encriptar("extracto_template_bni.docx",
 *                                "extracto_template_bni.docx.enc",
 *                                CHAVE_SECRETA)
 *  3. O .docx original é eliminado — fica só o .docx.enc em resources/templates/
 *  4. Em runtime, o Java desencripta em memória e processa
 *  5. O Word não consegue abrir o .docx.enc — é dados binários encriptados
 */
public class TemplateCrypto {

    private static final String ALGORITMO    = "AES/GCM/NoPadding";
    private static final int    IV_TAMANHO   = 12;   // bytes (96 bits — recomendado para GCM)
    private static final int    TAG_TAMANHO  = 128;  // bits (16 bytes — máximo GCM)
    private static final int    CHAVE_BITS   = 256;

    private TemplateCrypto() {}

    // ─────────────────────────────────────────────────────────────────────────
    // Encriptação (executar uma vez, fora da aplicação)
    // ─────────────────────────────────────────────────────────────────────────

    /**
     * Encripta um ficheiro .docx e guarda como .docx.enc.
     *
     * @param entradaDocx  caminho do .docx original
     * @param saidaEnc     caminho do .docx.enc encriptado
     * @param chaveBase64  chave AES-256 em Base64 (gerada por gerarChave())
     */
    public static void encriptar(String entradaDocx, String saidaEnc, String chaveBase64)
            throws Exception {

        byte[] docxBytes = Files.readAllBytes(Paths.get(entradaDocx));
        byte[] encBytes  = encriptarBytes(docxBytes, chaveBase64);
        Files.write(Paths.get(saidaEnc), encBytes);

        System.out.println("[OK] Template encriptado: " + saidaEnc);
        System.out.println("     Tamanho original:    " + docxBytes.length + " bytes");
        System.out.println("     Tamanho encriptado:  " + encBytes.length  + " bytes");
    }

    /**
     * Encripta bytes em memória.
     * Usado internamente e nos testes.
     */
    public static byte[] encriptarBytes(byte[] dados, String chaveBase64) throws Exception {
        SecretKey chave = chaveDeBase64(chaveBase64);

        // IV aleatório único para cada encriptação
        byte[] iv = new byte[IV_TAMANHO];
        new SecureRandom().nextBytes(iv);

        Cipher cipher = Cipher.getInstance(ALGORITMO);
        cipher.init(Cipher.ENCRYPT_MODE, chave, new GCMParameterSpec(TAG_TAMANHO, iv));

        byte[] ciphertext = cipher.doFinal(dados);

        // Formato: [IV (12 bytes)][ciphertext + auth tag]
        return ByteBuffer.allocate(iv.length + ciphertext.length)
                .put(iv)
                .put(ciphertext)
                .array();
    }

    // ─────────────────────────────────────────────────────────────────────────
    // Desencriptação (em runtime, dentro da aplicação)
    // ─────────────────────────────────────────────────────────────────────────

    /**
     * Desencripta um .docx.enc do classpath e devolve um InputStream
     * pronto para ser passado ao DocxTemplateProcessor.
     *
     * @param caminhoClasspath  ex: "/templates/extracto_template_bni.docx.enc"
     * @param chaveBase64       chave AES-256 em Base64
     * @return InputStream do .docx desencriptado (em memória — nunca toca o disco)
     */
    public static InputStream desencriptarDoClasspath(String caminhoClasspath, String chaveBase64)
            throws Exception {

        try (InputStream is = TemplateCrypto.class.getResourceAsStream(caminhoClasspath)) {
            if (is == null)
                throw new IllegalStateException("Template encriptado não encontrado: " + caminhoClasspath);

            byte[] encBytes  = is.readAllBytes();
            byte[] docxBytes = desencriptarBytes(encBytes, chaveBase64);
            return new ByteArrayInputStream(docxBytes);
        }
    }

    /**
     * Desencripta bytes em memória.
     * Se o ficheiro foi adulterado, o GCM lança AEADBadTagException.
     */
    public static byte[] desencriptarBytes(byte[] dados, String chaveBase64) throws Exception {
        SecretKey chave = chaveDeBase64(chaveBase64);

        ByteBuffer buffer = ByteBuffer.wrap(dados);

        // Extrair IV dos primeiros 12 bytes
        byte[] iv = new byte[IV_TAMANHO];
        buffer.get(iv);

        // Resto são ciphertext + auth tag
        byte[] ciphertext = new byte[buffer.remaining()];
        buffer.get(ciphertext);

        Cipher cipher = Cipher.getInstance(ALGORITMO);
        cipher.init(Cipher.DECRYPT_MODE, chave, new GCMParameterSpec(TAG_TAMANHO, iv));

        // Se o ficheiro foi adulterado, lança javax.crypto.AEADBadTagException
        return cipher.doFinal(ciphertext);
    }

    // ─────────────────────────────────────────────────────────────────────────
    // Gestão de chave
    // ─────────────────────────────────────────────────────────────────────────

    /**
     * Gera uma nova chave AES-256 aleatória e devolve em Base64.
     *
     * Executar uma vez:
     *   System.out.println(TemplateCrypto.gerarChave());
     *
     * Guardar o resultado em variável de ambiente ou Vault — NUNCA no código.
     */
    public static String gerarChave() throws Exception {
        KeyGenerator kg = KeyGenerator.getInstance("AES");
        kg.init(CHAVE_BITS, new SecureRandom());
        return Base64.getEncoder().encodeToString(kg.generateKey().getEncoded());
    }

    private static SecretKey chaveDeBase64(String chaveBase64) {
        byte[] keyBytes = Base64.getDecoder().decode(chaveBase64);
        return new SecretKeySpec(keyBytes, "AES");
    }
}
