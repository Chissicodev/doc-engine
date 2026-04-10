package mz.co.bni.document.model;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;

public class ExtractoDocumento {

    // ── Campos estáticos ──────────────────────────────────────────────────────
    private String        numeroDocumento;
    private String        nomeCliente;
    private String        numeroConta;
    private String        nifNuit;
    private String        nomeAgencia;
    private String        moeda;
    private LocalDate     dataInicio;
    private LocalDate     dataFim;
    private LocalDateTime dataGeracao;

    // ── Saldos ────────────────────────────────────────────────────────────────
    private BigDecimal saldoInicial;
    private BigDecimal totalDebitos;
    private BigDecimal totalCreditos;
    private BigDecimal saldoFinal;
    private BigDecimal saldoDisponivel;

    // ── Tabela 1: Movimentos ──────────────────────────────────────────────────
    private List<Movimento> movimentos;

    // ── Tabela 2: Cheques emitidos ────────────────────────────────────────────
    private List<Cheque> cheques;

    // ─────────────────────────────────────────────────────────────────────────

    public static class Movimento {
        private LocalDate  data;
        private String     descricao;
        private String     referencia;
        private BigDecimal debito;
        private BigDecimal credito;

        public Movimento() {}
        public Movimento(LocalDate data, String descricao, String referencia,
                         BigDecimal debito, BigDecimal credito) {
            this.data = data; this.descricao = descricao; this.referencia = referencia;
            this.debito = debito; this.credito = credito;
        }
        public LocalDate  getData()       { return data; }
        public String     getDescricao()  { return descricao; }
        public String     getReferencia() { return referencia; }
        public BigDecimal getDebito()     { return debito; }
        public BigDecimal getCredito()    { return credito; }
    }

    public enum EstadoCheque { COMPENSADO, PENDENTE, DEVOLVIDO }

    public static class Cheque {
        private String       numero;
        private String       beneficiario;
        private BigDecimal   valor;
        private LocalDate    dataEmissao;
        private EstadoCheque estado;

        public Cheque() {}
        public Cheque(String numero, String beneficiario, BigDecimal valor,
                      LocalDate dataEmissao, EstadoCheque estado) {
            this.numero = numero; this.beneficiario = beneficiario; this.valor = valor;
            this.dataEmissao = dataEmissao; this.estado = estado;
        }
        public String       getNumero()       { return numero; }
        public String       getBeneficiario() { return beneficiario; }
        public BigDecimal   getValor()        { return valor; }
        public LocalDate    getDataEmissao()  { return dataEmissao; }
        public EstadoCheque getEstado()       { return estado; }
    }

    // ── Builder ───────────────────────────────────────────────────────────────
    public static Builder builder() { return new Builder(); }

    public static class Builder {
        private final ExtractoDocumento o = new ExtractoDocumento();
        public Builder numeroDocumento(String v)    { o.numeroDocumento = v;  return this; }
        public Builder nomeCliente(String v)         { o.nomeCliente = v;      return this; }
        public Builder numeroConta(String v)         { o.numeroConta = v;      return this; }
        public Builder nifNuit(String v)             { o.nifNuit = v;          return this; }
        public Builder nomeAgencia(String v)         { o.nomeAgencia = v;      return this; }
        public Builder moeda(String v)               { o.moeda = v;            return this; }
        public Builder dataInicio(LocalDate v)       { o.dataInicio = v;       return this; }
        public Builder dataFim(LocalDate v)          { o.dataFim = v;          return this; }
        public Builder dataGeracao(LocalDateTime v)  { o.dataGeracao = v;      return this; }
        public Builder saldoInicial(BigDecimal v)    { o.saldoInicial = v;     return this; }
        public Builder totalDebitos(BigDecimal v)    { o.totalDebitos = v;     return this; }
        public Builder totalCreditos(BigDecimal v)   { o.totalCreditos = v;    return this; }
        public Builder saldoFinal(BigDecimal v)      { o.saldoFinal = v;       return this; }
        public Builder saldoDisponivel(BigDecimal v) { o.saldoDisponivel = v;  return this; }
        public Builder movimentos(List<Movimento> v) { o.movimentos = v;       return this; }
        public Builder cheques(List<Cheque> v)       { o.cheques = v;          return this; }
        public ExtractoDocumento build()             { return o; }
    }

    // ── Getters ───────────────────────────────────────────────────────────────
    public String          getNumeroDocumento()  { return numeroDocumento; }
    public String          getNomeCliente()       { return nomeCliente; }
    public String          getNumeroConta()       { return numeroConta; }
    public String          getNifNuit()           { return nifNuit; }
    public String          getNomeAgencia()       { return nomeAgencia; }
    public String          getMoeda()             { return moeda; }
    public LocalDate       getDataInicio()        { return dataInicio; }
    public LocalDate       getDataFim()           { return dataFim; }
    public LocalDateTime   getDataGeracao()       { return dataGeracao; }
    public BigDecimal      getSaldoInicial()      { return saldoInicial; }
    public BigDecimal      getTotalDebitos()      { return totalDebitos; }
    public BigDecimal      getTotalCreditos()     { return totalCreditos; }
    public BigDecimal      getSaldoFinal()        { return saldoFinal; }
    public BigDecimal      getSaldoDisponivel()   { return saldoDisponivel; }
    public List<Movimento> getMovimentos()        { return movimentos; }
    public List<Cheque>    getCheques()           { return cheques; }
}
