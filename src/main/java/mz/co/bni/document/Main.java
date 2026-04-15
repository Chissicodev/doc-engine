package mz.co.bni.document;

import java.io.IOException;
import java.io.InputStream;
import java.math.BigDecimal;
import java.math.RoundingMode;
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

	public static void main(String[] args) throws Exception {
		System.out.println("================================================");
	}

	// ── Utilitários ───────────────────────────────────────────────────────────

	private static InputStream openTemplate(String path) {
		InputStream tpl = Main.class.getResourceAsStream(path);
		if (tpl == null)
			throw new IllegalStateException("Template não encontrado: " + path);
		return tpl;
	}

}
