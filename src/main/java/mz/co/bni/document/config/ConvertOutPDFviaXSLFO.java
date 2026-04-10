package mz.co.bni.document.config;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;

import mz.co.bni.document.Main;
import org.apache.fop.apps.FOUserAgent;
import org.apache.fop.apps.FopFactory;
import org.apache.fop.apps.FopFactoryBuilder;
import org.docx4j.Docx4J;
import org.docx4j.XmlUtils;
import org.docx4j.convert.out.FOSettings;
import org.docx4j.convert.out.fo.renderers.FORendererApacheFOP;
import org.docx4j.fonts.BestMatchingMapper;
import org.docx4j.fonts.Mapper;
import org.docx4j.fonts.PhysicalFont;
import org.docx4j.fonts.PhysicalFonts;
import org.docx4j.jaxb.Context;
import org.docx4j.model.fields.FieldUpdater;
import org.docx4j.openpackaging.packages.WordprocessingMLPackage;

public class ConvertOutPDFviaXSLFO {

	protected static String inputfilepath;
	protected static String outputfilepath;

	static {
		inputfilepath = null;
		saveFO = true;
	}

	static boolean saveFO;

	private static InputStream abrirTemplate(String caminho) {
		InputStream tpl = Main.class.getResourceAsStream(caminho);
		if (tpl == null) {
			throw new IllegalStateException("Template não encontrado: " + caminho);
		}
		return tpl;
	}

	public static void main(String[] args) throws Exception {

		try {
			getInputFilePath(args);
			getOutputFilePath(args);
		}
		catch (IllegalArgumentException e) {
			System.err.println(e.getMessage());
			return;
		}

		String regex = ".*(calibri|camb|cour|arial|times|comic|georgia|impact|LSANS|pala|tahoma|trebuc|verdana|symbol|webdings|wingding).*";
		PhysicalFonts.setRegex(regex);

		WordprocessingMLPackage wordMLPackage;
		if (inputfilepath == null) {
			System.out.println("No input path passed, creating dummy document");
			wordMLPackage = WordprocessingMLPackage.createPackage();
		}
		else {
			Path inputPath = Paths.get(inputfilepath);
			if (!Files.exists(inputPath)) {
				throw new IllegalArgumentException("Input DOCX not found: " + inputfilepath);
			}
			System.out.println("Loading file from " + inputfilepath);
			try (FileInputStream fis = new FileInputStream(inputPath.toFile())) {
				wordMLPackage = WordprocessingMLPackage.load(fis);
			}
		}

		FieldUpdater updater = null;

		Mapper fontMapper = new BestMatchingMapper();
		wordMLPackage.setFontMapper(fontMapper);

		PhysicalFont font = PhysicalFonts.get("Arial Unicode MS");

		FOSettings foSettings = new FOSettings(wordMLPackage);
		System.out.println(XmlUtils.marshaltoString(foSettings.getFopConfig(), Context.getFopConfigContext()));

		if (saveFO && inputfilepath != null) {
			foSettings.setFoDumpFile(new File(inputfilepath + ".fo"));
		}

		FopFactoryBuilder fopFactoryBuilder = FORendererApacheFOP.getFopFactoryBuilder(foSettings);
		FopFactory fopFactory = fopFactoryBuilder.build();

		FOUserAgent foUserAgent = FORendererApacheFOP.getFOUserAgent(foSettings, fopFactory);
		foUserAgent.setTitle("my title");

		try {
//			OutputStream os = Files.newOutputStream(Paths.get(outputfilepath));
			ByteArrayOutputStream out = new ByteArrayOutputStream();

			Docx4J.toFO(foSettings, out, Docx4J.FLAG_EXPORT_PREFER_XSL);
		}
		catch (Exception ex) {
			throw new RuntimeException("PDF conversion failed. This is often caused by a broken embedded image (especially PNG). "
					+ "Try re-saving/replacing the PNG images in the DOCX, then run again.", ex);
		}

		System.out.println("Saved: " + outputfilepath);

		if (wordMLPackage.getMainDocumentPart().getFontTablePart() != null) {
			wordMLPackage.getMainDocumentPart().getFontTablePart().deleteEmbeddedFontTempFiles();
		}

		updater = null;
		foSettings = null;
		wordMLPackage = null;
	}

	protected static void getInputFilePath(String[] args) throws IllegalArgumentException {
		if (args != null && args.length > 0) {
			inputfilepath = args[0];
		}
		else {
			inputfilepath = "cenario_b_extracto.docx";
		}
	}

	protected static void getOutputFilePath(String[] args) throws IllegalArgumentException {
		if (args != null && args.length > 1) {
			outputfilepath = args[1];
		}
		else {
			outputfilepath = "OUT_FontContent.pdf";
		}
	}
}