package mz.co.bni.document.config;

import mz.co.bni.document.engine.TemplateCrypto;

import java.nio.file.Files;
import java.nio.file.Paths;

/**
 * Utilitário de linha de comando para gestão de templates encriptados.
 *
 * ── Comandos ──────────────────────────────────────────────────────────────────
 *
 *  1. Gerar chave AES-256:
 *       java -cp ... TemplateEncriptador gerar-chave
 *
 *  2. Encriptar template:
 *       java -cp ... TemplateEncriptador encriptar \
 *            extracto_template_bni.docx \
 *            extracto_template_bni.docx.enc \
 *            <chave-base64>
 *
 *  3. Verificar (desencriptar e confirmar que é um .docx válido):
 *       java -cp ... TemplateEncriptador verificar \
 *            extracto_template_bni.docx.enc \
 *            <chave-base64>
 *
 * ── Procedimento completo ─────────────────────────────────────────────────────
 *
 *  Passo 1: Gerar chave (apenas uma vez — guardar em local seguro)
 *    → java ... TemplateEncriptador gerar-chave
 *    → Copiar a chave para variável de ambiente: TEMPLATE_KEY=<valor>
 *
 *  Passo 2: Receber .docx da equipa de design e encriptar
 *    → java ... TemplateEncriptador encriptar template.docx template.docx.enc $TEMPLATE_KEY
 *
 *  Passo 3: Copiar o .docx.enc para src/main/resources/templates/
 *    → O .docx original pode ser eliminado ou guardado em repositório privado
 *
 *  Passo 4: Compilar e fazer deploy — o .docx.enc vai dentro do JAR
 */
public class TemplateEncriptador {

    public static void main(String[] args) throws Exception {

        if (args.length == 0) {
            mostrarAjuda();
            return;
        }

        switch (args[0]) {

            case "gerar-chave" -> {
                String chave = TemplateCrypto.gerarChave();
                System.out.println("Chave AES-256 gerada (Base64):");
                System.out.println(chave);
                System.out.println();
                System.out.println("Guarde esta chave em local seguro (Vault, variável de ambiente).");
                System.out.println("Nunca a coloque no código fonte.");
            }

            case "encriptar" -> {
                if (args.length < 4) {
                    System.err.println("Uso: encriptar <entrada.docx> <saida.docx.enc> <chave-base64>");
                    System.exit(1);
                }
                TemplateCrypto.encriptar(args[1], args[2], args[3]);
            }

            case "verificar" -> {
                if (args.length < 3) {
                    System.err.println("Uso: verificar <ficheiro.docx.enc> <chave-base64>");
                    System.exit(1);
                }
                byte[] encBytes  = Files.readAllBytes(Paths.get(args[1]));
                byte[] docxBytes = TemplateCrypto.desencriptarBytes(encBytes, args[2]);

                // Verificar assinatura do formato DOCX (PK ZIP magic bytes)
                if (docxBytes.length > 4
                        && docxBytes[0] == 0x50 && docxBytes[1] == 0x4B
                        && docxBytes[2] == 0x03 && docxBytes[3] == 0x04) {
                    System.out.println("[OK] Ficheiro válido — desencriptado com sucesso.");
                    System.out.println("     Tamanho: " + docxBytes.length + " bytes");
                } else {
                    System.err.println("[ERRO] O ficheiro desencriptado não é um .docx válido.");
                    System.exit(1);
                }
            }

            default -> mostrarAjuda();
        }
    }

    private static void mostrarAjuda() {
        System.out.println("""
            BNI Template Encriptador — Comandos:
              gerar-chave
              encriptar <entrada.docx> <saida.docx.enc> <chave>
              verificar <ficheiro.docx.enc> <chave>
            """);
    }
}
