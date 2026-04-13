package mz.co.bni.document;

import mz.co.bni.document.config.WordToPdfConverter;

import java.io.IOException;
import java.io.InputStream;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.text.DecimalFormat;
import java.text.DecimalFormatSymbols;
import java.util.*;

/**
 * Demonstração com a API de mapa único.
 *
 * O engine inspecciona o tipo de cada valor:
 *   byte[]   → imagem
 *   List<?>  → tabela (atributos descobertos por reflexão)
 *   outros   → campo estático
 */
public class Main {

	// ── Objectos de domínio ───────────────────────────────────────────────────
	// A ordem dos campos determina a ordem das colunas na tabela.

	public static class Movimento {

		private final String data;
		private final String descricao;
		private final String referencia;
		private final String debito;
		private final String credito;

		public Movimento(String data, String descricao, String referencia, String debito, String credito) {
			this.data = data;
			this.descricao = descricao;
			this.referencia = referencia;
			this.debito = debito;
			this.credito = credito;
		}

		public String getData() {return data;}

		public String getDescricao() {return descricao;}

		public String getReferencia() {return referencia;}

		public String getDebito() {return debito;}

		public String getCredito() {return credito;}
	}

	public static class Cheque {

		private final String numero;
		private final String beneficiario;
		private final String valor;
		private final String dataEmissao;
		private final String estado;

		public Cheque(String numero, String beneficiario, String valor, String dataEmissao, String estado) {
			this.numero = numero;
			this.beneficiario = beneficiario;
			this.valor = valor;
			this.dataEmissao = dataEmissao;
			this.estado = estado;
		}

		public String getNumero() {return numero;}

		public String getBeneficiario() {return beneficiario;}

		public String getValor() {return valor;}

		public String getDataEmissao() {return dataEmissao;}

		public String getEstado() {return estado;}
	}

	// ─────────────────────────────────────────────────────────────────────────

	public static void main(String[] args) throws Exception {
		System.out.println("================================================");
		System.out.println("  BNI Document Engine — Mapa Único");
		System.out.println("================================================");

		DocumentoEngine engine = DocumentoEngine.criar();
		String LIBRE_OFFICE_HOME = "C:\\Users\\herminio.chissico\\DevTools\\programs\\LibreOfficePortable\\App\\libreoffice\\program\\soffice.exe";

		boolean gerarPdf = args.length > 0;
//		if (gerarPdf)
			engine.comLibreOffice(LIBRE_OFFICE_HOME);
		System.out.println("[MODO] " + (gerarPdf ? "DOCX + PDF" : "Apenas DOCX"));

		// ── Imagens do classpath ──────────────────────────────────────────────
		byte[] logoBytes = lerRecurso("/images/logo_banco.jpeg");
		byte[] assin1Bytes = lerRecurso("/images/assinatura_1.png");
		byte[] assin2Bytes = lerRecurso("/images/assinatura_2.png");

		List<Movimento> movimentos = List.of(new Movimento("01/01/2025", "Depósito em numerário — Caixa Principal", "DEP-001", "", fmt("500000.00")),
				new Movimento("10/01/2025", "Transferência recebida — MPDC", "TRF-042", "", fmt("1200000.00")),
				new Movimento("15/01/2025", "Pagamento fornecedor — Electricidade de Moç.", "PAG-018", fmt("85000.00"), ""),
				new Movimento("20/01/2025", "Comissão de manutenção de conta — Jan. 2025", "COM-001", fmt("2500.00"), ""),
				new Movimento("25/01/2025", "Transferência emitida — BCI Maputo", "TRF-099", fmt("300000.00"), ""));

		List<Cheque> cheques = List.of(new Cheque("0001234", "Construtora ABC, Lda.", fmt("450000.00"), "03/02/2025", "Compensado"),
				new Cheque("0001235", "Fornecedor de Material XYZ", fmt("280000.00"), "10/02/2025", "Compensado"),
				new Cheque("0001236", "Consultoria Técnica Nacional", fmt("120000.00"), "15/02/2025", "Pendente"),
				new Cheque("0001237", "João Baptista Mazembe", fmt("100000.00"), "20/02/2025", "Devolvido"));

		DocumentoRequest cenarioB = DocumentoRequest.builder().template(abrirTemplate("/templates/extracto_template_bni.docx"))

				.dado("numeroDocumento", "EXT-2025-000143").dado("nomeCliente", "Fundo de Pensões dos Trabalhadores do Estado")
				.dado("numeroConta", formatarConta("987654321")).dado("nifNuit", "400987654321")
				.dado("nomeAgencia", "Agência Beira — Rua Major Serpa Pinto").dado("moeda", "MZN").dado("dataInicio", "01/02/2025")
				.dado("dataFim", "28/02/2025").dado("dataGeracao", "08/Abr/2026").dado("saldoInicial", fmt("5000000.00"))
				.dado("totalDebitos", fmt("950000.00")).dado("totalCreditos", fmt("0.00")).dado("saldoFinal", fmt("4050000.00"))
				.dado("saldoDisponivel", fmt("4050000.00")).dado("totalMovimentos", "0").dado("totalCheques", String.valueOf(cheques.size()))
				.dado("totalChequesCompensados", fmt("730000.00"))

				// List vazia → tabela "movimento" com linha em branco
				.dado("movimento", Collections.emptyList())

				// List<Cheque> → tabela "cheque"
				// engine descobre: numero, beneficiario, valor, dataEmissao, estado
				.dado("cheque", cheques).dado("movimento", movimentos)

				.dado("IMAGE_LOGO_BANCO", logoBytes).dado("IMAGE_ASSINATURA_1", assin1Bytes).dado("IMAGE_ASSINATURA_2", assin2Bytes)

				.build();

		gravaPDF(engine.gerarDocx(cenarioB), "cenario_b_extracto.pdf");
//		gravar(engine.gerarPdf(cenarioB), "cenario_b_extracto.pdf");

		System.out.println("\n================================================");
		System.out.println("  Concluído.");
		System.out.println("================================================");
	}

	// ── Utilitários ───────────────────────────────────────────────────────────

	private static InputStream abrirTemplate(String caminho) {
		InputStream tpl = Main.class.getResourceAsStream(caminho);
		if (tpl == null)
			throw new IllegalStateException("Template não encontrado: " + caminho);
		return tpl;
	}

	private static byte[] lerRecurso(String caminho) throws IOException {
		try (InputStream s = Main.class.getResourceAsStream(caminho)) {
			if (s == null) {
				System.out.println("  [IMG] Não encontrado: " + caminho);
				return null;
			}
			System.out.println("  [IMG] Carregado: " + caminho);
			return s.readAllBytes();
		}
	}

	private static String fmt(String valor) {
		DecimalFormatSymbols sym = new DecimalFormatSymbols();
		sym.setGroupingSeparator('.');
		sym.setDecimalSeparator(',');
		return new DecimalFormat("#,##0.00", sym).format(new BigDecimal(valor).setScale(2, RoundingMode.HALF_UP));
	}

	private static String formatarConta(String c) {
		if (c == null || c.length() < 9)
			return c;
		return c.substring(0, 4) + "." + c.substring(4, 8) + "." + c.substring(8);
	}

	private static void gravar(byte[] dados, String nome) throws IOException {
		Path p = Paths.get(nome);
		Files.write(p, dados);
		System.out.println("  [OK] " + p.toAbsolutePath());
	}


	private static void gravaPDF(byte[] dados, String nome) throws Exception {
		gravar(new WordToPdfConverter().convert(dados), nome);
	}
}
