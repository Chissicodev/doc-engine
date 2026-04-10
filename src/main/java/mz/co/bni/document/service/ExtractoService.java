package mz.co.bni.document.service;

import mz.co.bni.document.engine.DocxTemplateProcessor;
import mz.co.bni.document.engine.LibreOfficeConverter;
import mz.co.bni.document.model.ExtractoDocumento;
import mz.co.bni.document.model.ExtractoDocumento.Cheque;
import mz.co.bni.document.model.ExtractoDocumento.EstadoCheque;
import mz.co.bni.document.model.ExtractoDocumento.Movimento;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.InputStream;
import mz.co.bni.document.engine.TemplateCrypto;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.text.DecimalFormat;
import java.text.DecimalFormatSymbols;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.*;

public class ExtractoService {

    private static final Logger log = LoggerFactory.getLogger(ExtractoService.class);

    // Ficheiro encriptado — ilegível fora da aplicação Java
    // Para usar o .docx original (sem encriptação): substituir por "/templates/extracto_template_bni.docx"
    private static final String TEMPLATE     = "/templates/extracto_template_bni.docx.enc";

    // Chave AES-256 em Base64 — carregar de variável de ambiente ou Vault
    // NUNCA colocar a chave hardcoded em produção
    private static final String TEMPLATE_KEY =
            System.getenv().getOrDefault("TEMPLATE_KEY", "CHAVE_NAO_CONFIGURADA");
    private static final DateTimeFormatter FMT_DATA      = DateTimeFormatter.ofPattern("dd/MM/yyyy");
    private static final DateTimeFormatter FMT_DATA_HORA = DateTimeFormatter.ofPattern("dd/MMM/yyyy");

    private final DocxTemplateProcessor processor;
    private final LibreOfficeConverter  loConverter;

    public ExtractoService(DocxTemplateProcessor processor, LibreOfficeConverter loConverter) {
        this.processor   = processor;
        this.loConverter = loConverter;
    }

    public ExtractoService(DocxTemplateProcessor processor) {
        this(processor, null);
    }

    // ── API ───────────────────────────────────────────────────────────────────

    /** Gera DOCX sem imagens personalizadas. */
    public byte[] gerarDocx(ExtractoDocumento e) throws Exception {
        return gerarDocx(e, Map.of());
    }

    /**
     * Gera DOCX com imagens personalizadas (logo e assinaturas).
     *
     * Chaves reconhecidas pelo template:
     *   "IMAGE_LOGO_BANCO"   → logótipo do banco (topo esquerdo)
     *   "IMAGE_ASSINATURA_1" → primeira assinatura (fundo esquerdo)
     *   "IMAGE_ASSINATURA_2" → segunda assinatura (fundo direito)
     *
     * @param imagens mapa { altText → bytes PNG/JPG }
     */
    public byte[] gerarDocx(ExtractoDocumento e, Map<String, byte[]> imagens) throws Exception {
        log.info("Gerando DOCX — conta={}, imagens={}", e.getNumeroConta(), imagens.keySet());

        try (InputStream tpl = getClass().getResourceAsStream(TEMPLATE)) {
            if (tpl == null) throw new IllegalStateException("Template não encontrado: " + TEMPLATE);

            Map<String, String>                    campos  = construirCampos(e);
            Map<String, List<Map<String, String>>> tabelas = new LinkedHashMap<>();
            tabelas.put("movimento", construirLinhasMovimentos(e.getMovimentos()));
            tabelas.put("cheque",    construirLinhasCheques(e.getCheques()));

            return processor.processar(tpl, campos, tabelas, imagens);
        }
    }

    /** Gera PDF sem imagens personalizadas. */
    public byte[] gerarPdf(ExtractoDocumento e) throws Exception {
        return gerarPdf(e, Map.of());
    }

    /** Gera PDF com imagens personalizadas. */
    public byte[] gerarPdf(ExtractoDocumento e, Map<String, byte[]> imagens) throws Exception {
        if (loConverter == null) throw new IllegalStateException("LibreOfficeConverter não configurado.");
        return loConverter.converter(gerarDocx(e, imagens));
    }

    // ── Campos estáticos ──────────────────────────────────────────────────────

    private Map<String, String> construirCampos(ExtractoDocumento e) {
        Map<String, String> m = new LinkedHashMap<>();

        m.put("numeroDocumento",  e.getNumeroDocumento());
        m.put("nomeCliente",      e.getNomeCliente());
        m.put("numeroConta",      formatarConta(e.getNumeroConta()));
        m.put("nifNuit",          e.getNifNuit());
        m.put("nomeAgencia",      e.getNomeAgencia());
        m.put("moeda",            e.getMoeda());
        m.put("dataInicio",       e.getDataInicio().format(FMT_DATA));
        m.put("dataFim",          e.getDataFim().format(FMT_DATA));
        m.put("dataGeracao",      LocalDateTime.now().format(FMT_DATA_HORA));

        m.put("saldoInicial",     fmt(e.getSaldoInicial()));
        m.put("totalDebitos",     fmt(e.getTotalDebitos()));
        m.put("totalCreditos",    fmt(e.getTotalCreditos()));
        m.put("saldoFinal",       fmt(e.getSaldoFinal()));
        m.put("saldoDisponivel",  fmt(e.getSaldoDisponivel()));

        int totalMov = e.getMovimentos() != null ? e.getMovimentos().size() : 0;
        m.put("totalMovimentos",  String.valueOf(totalMov));

        List<Cheque> cheques = e.getCheques() != null ? e.getCheques() : List.of();
        m.put("totalCheques", String.valueOf(cheques.size()));

        BigDecimal compensado = cheques.stream()
                .filter(c -> c.getEstado() == EstadoCheque.COMPENSADO)
                .map(Cheque::getValor)
                .filter(Objects::nonNull)
                .reduce(BigDecimal.ZERO, BigDecimal::add);
        m.put("totalChequesCompensados", fmt(compensado));

        return m;
    }

    // ── Tabela 1: Movimentos ──────────────────────────────────────────────────

    private List<Map<String, String>> construirLinhasMovimentos(List<Movimento> movimentos) {
        if (movimentos == null || movimentos.isEmpty()) {
            return List.of(linhaVazia("data", "descricao", "referencia", "debito", "credito"));
        }
        List<Map<String, String>> linhas = new ArrayList<>();
        for (Movimento mov : movimentos) {
            Map<String, String> l = new LinkedHashMap<>();
            l.put("data",       mov.getData().format(FMT_DATA));
            l.put("descricao",  mov.getDescricao());
            l.put("referencia", nullParaVazio(mov.getReferencia()));
            l.put("debito",     mov.getDebito()  != null ? fmt(mov.getDebito())  : "");
            l.put("credito",    mov.getCredito() != null ? fmt(mov.getCredito()) : "");
            linhas.add(l);
        }
        return linhas;
    }

    // ── Tabela 2: Cheques ─────────────────────────────────────────────────────

    private List<Map<String, String>> construirLinhasCheques(List<Cheque> cheques) {
        if (cheques == null || cheques.isEmpty()) {
            return List.of(linhaVazia("numero", "beneficiario", "valor", "dataEmissao", "estado"));
        }
        List<Map<String, String>> linhas = new ArrayList<>();
        for (Cheque cheque : cheques) {
            Map<String, String> l = new LinkedHashMap<>();
            l.put("numero",       cheque.getNumero());
            l.put("beneficiario", cheque.getBeneficiario());
            l.put("valor",        fmt(cheque.getValor()));
            l.put("dataEmissao",  cheque.getDataEmissao().format(FMT_DATA));
            l.put("estado",       formatarEstado(cheque.getEstado()));
            linhas.add(l);
        }
        return linhas;
    }

    // ── Utilitários ───────────────────────────────────────────────────────────

    private Map<String, String> linhaVazia(String... chaves) {
        Map<String, String> m = new LinkedHashMap<>();
        for (String chave : chaves) m.put(chave, "");
        return m;
    }

    private String formatarEstado(EstadoCheque estado) {
        if (estado == null) return "";
        return switch (estado) {
            case COMPENSADO -> "Compensado";
            case PENDENTE   -> "Pendente";
            case DEVOLVIDO  -> "Devolvido";
        };
    }

    private String fmt(BigDecimal valor) {
        if (valor == null) return "";
        DecimalFormatSymbols sym = new DecimalFormatSymbols();
        sym.setGroupingSeparator('.');
        sym.setDecimalSeparator(',');
        return new DecimalFormat("#,##0.00", sym).format(valor.setScale(2, RoundingMode.HALF_UP));
    }

    private String formatarConta(String conta) {
        if (conta == null || conta.length() < 9) return conta;
        return conta.substring(0, 4) + "." + conta.substring(4, 8) + "." + conta.substring(8);
    }

    private String nullParaVazio(String s) {
        return s != null ? s : "";
    }
}
