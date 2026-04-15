/*
 * Copyright (c) 2011- 2026 BNI. All rights reserved.
 */
package mz.co.bni.document.model;

import lombok.AllArgsConstructor;
import lombok.Data;

import java.io.Serializable;
import java.util.List;
import java.util.Map;

/**
 * @author herminio.chissico
 * Created on 4/13/2026
 */

@Data
@AllArgsConstructor
public class ReportData implements Serializable {

	private static final long serialVersionUID = 1L;

	private Map<String, String> fields;
	private Map<String, List<Object>> tables;
	private Map<String, byte[]> images;




	@Data
	public class Result {
		private byte[] docx;
		private byte[] pdf;
		public boolean hasPdf() {return pdf != null;}
	}

}
