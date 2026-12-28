package com.jmerge.parsers;

import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.text.PDFTextStripper;
import org.apache.poi.hssf.usermodel.HSSFWorkbook;
import org.apache.poi.hwpf.HWPFDocument;
import org.apache.poi.hwpf.extractor.WordExtractor;
import org.apache.poi.ss.usermodel.Cell;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.ss.usermodel.Sheet;
import org.apache.poi.ss.usermodel.Workbook;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.apache.poi.xwpf.extractor.XWPFWordExtractor;
import org.apache.poi.xwpf.usermodel.XWPFDocument;
import org.apache.tika.Tika;
import org.odftoolkit.odfdom.doc.OdfTextDocument;

import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Locale;

public class DocumentParser {

    public String extractText(Path file) throws Exception {
        if (file == null || file.getFileName() == null) {
            return "";
        }
        String name = file.getFileName().toString().toLowerCase(Locale.ROOT);
        if (name.endsWith(".docx")) {
            try (InputStream is = Files.newInputStream(file);
                 XWPFDocument doc = new XWPFDocument(is);
                 XWPFWordExtractor ext = new XWPFWordExtractor(doc)) {
                return ext.getText();
            }
        }
        if (name.endsWith(".doc")) {
            try (InputStream is = Files.newInputStream(file);
                 HWPFDocument doc = new HWPFDocument(is);
                 WordExtractor ext = new WordExtractor(doc)) {
                return ext.getText();
            }
        }
        if (name.endsWith(".xlsx")) {
            StringBuilder sb = new StringBuilder();
            try (InputStream is = Files.newInputStream(file);
                 XSSFWorkbook wb = new XSSFWorkbook(is)) {
                appendWorkbook(sb, wb);
            }
            return sb.toString();
        }
        if (name.endsWith(".xls")) {
            StringBuilder sb = new StringBuilder();
            try (InputStream is = Files.newInputStream(file);
                 HSSFWorkbook wb = new HSSFWorkbook(is)) {
                appendWorkbook(sb, wb);
            }
            return sb.toString();
        }
        if (name.endsWith(".pdf")) {
            try (PDDocument doc = Loader.loadPDF(file.toFile())) {
                return new PDFTextStripper().getText(doc);
            }
        }
        if (name.endsWith(".odt")) {
            try (OdfTextDocument doc = OdfTextDocument.loadDocument(file.toFile())) {
                return doc.getContentRoot().getTextContent();
            }
        }
        return new Tika().parseToString(file);
    }

    private void appendWorkbook(StringBuilder sb, Workbook wb) {
        for (int i = 0; i < wb.getNumberOfSheets(); i++) {
            Sheet sheet = wb.getSheetAt(i);
            sb.append("=== Sheet: ").append(sheet.getSheetName()).append(" ===\n");
            for (Row row : sheet) {
                int lastCol = row.getLastCellNum();
                for (int c = 0; c < lastCol; c++) {
                    if (c > 0) {
                        sb.append('\t');
                    }
                    Cell cell = row.getCell(c);
                    if (cell != null) {
                        sb.append(cell.toString());
                    }
                }
                sb.append('\n');
            }
        }
    }
}