package mz.co.bni.document;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Objects;

/**
 * Descreve uma tabela variável num template DOCX.
 *
 * Composta por:
 *   - prefixo    → identifica a tabela no template (ex: "movimento")
 *                  Os placeholders serão ${movimento.data}, ${movimento.descricao}, etc.
 *
 *   - cabecalho  → lista de nomes de atributos/colunas, pela ordem das colunas do template
 *                  ex: ["data", "descricao", "referencia", "debito", "credito"]
 *
 *   - linhas     → lista de objectos de domínio (Movimento, Cheque, Proposta, etc.)
 *                  Para cada objecto, o engine lê o valor de cada atributo do cabeçalho
 *                  via getter (getXxx()) ou acesso directo ao campo.
 *
 * ── Correspondência cabeçalho ↔ objecto ─────────────────────────────────────
 *
 *   cabecalho: ["data", "descricao", "valor"]
 *
 *   Objecto Movimento:
 *     getDate()   → não encontrado
 *     getData()   → "01/01/2025"     ← getter convencional Java (get + capitalize)
 *     getDescricao() → "Depósito"
 *     getValor()     → "500.000,00"
 *
 *   Mapa gerado para a linha:
 *     { "movimento.data" → "01/01/2025",
 *       "movimento.descricao" → "Depósito",
 *       "movimento.valor" → "500.000,00" }
 *
 * ── Uso ──────────────────────────────────────────────────────────────────────
 *
 *   TabelaDocumento tabela = TabelaDocumento.builder()
 *       .prefixo("movimento")
 *       .cabecalho("data", "descricao", "referencia", "debito", "credito")
 *       .linhas(listaDeMovimentos)
 *       .build();
 */
public class TabelaDocumento {

    private final String       prefixo;
    private final List<String> cabecalho;
    private final List<Object> linhas;

    private TabelaDocumento(Builder b) {
        this.prefixo   = b.prefixo;
        this.cabecalho = Collections.unmodifiableList(b.cabecalho);
        this.linhas    = Collections.unmodifiableList(b.linhas);
    }

    public String       getPrefixo()   { return prefixo;   }
    public List<String> getCabecalho() { return cabecalho; }
    public List<Object> getLinhas()    { return linhas;    }

    public boolean estaVazia() { return linhas.isEmpty(); }

    // ── Builder ───────────────────────────────────────────────────────────────

    public static Builder builder() { return new Builder(); }

    public static class Builder {

        private String             prefixo;
        private final List<String> cabecalho = new ArrayList<>();
        private final List<Object> linhas    = new ArrayList<>();

        /** Prefixo que identifica esta tabela no template. */
        public Builder prefixo(String prefixo) {
            this.prefixo = prefixo;
            return this;
        }

        /**
         * Define as colunas da tabela pela ordem em que aparecem no template.
         * Cada nome de coluna deve corresponder a um atributo (getter) do objecto de linha.
         */
        public Builder cabecalho(String... colunas) {
            cabecalho.addAll(List.of(colunas));
            return this;
        }

        /** Define as colunas a partir de uma lista. */
        public Builder cabecalho(List<String> colunas) {
            cabecalho.addAll(colunas);
            return this;
        }

        /**
         * Define a lista de objectos de domínio que representam as linhas da tabela.
         * Aceita qualquer tipo de objecto — a leitura dos valores é feita por reflexão.
         */
        public Builder linhas(List<?> linhas) {
            if (linhas != null) this.linhas.addAll(linhas);
            return this;
        }

        /** Adiciona uma única linha. */
        public Builder linha(Object linha) {
            if (linha != null) linhas.add(linha);
            return this;
        }

        public TabelaDocumento build() {
            Objects.requireNonNull(prefixo,   "prefixo é obrigatório");
            Objects.requireNonNull(cabecalho, "cabecalho é obrigatório");
            if (cabecalho.isEmpty()) throw new IllegalStateException("cabecalho não pode ser vazio");
            return new TabelaDocumento(this);
        }
    }
}
