package com.otoil.reporting.export.service.excel;

import com.otoil.reporting.export.domain.ProductionRecord;
import lombok.extern.slf4j.Slf4j;
import org.apache.poi.ss.usermodel.Cell;
import org.apache.poi.ss.usermodel.CellStyle;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.xssf.streaming.SXSSFSheet;
import org.apache.poi.xssf.streaming.SXSSFWorkbook;

import java.io.IOException;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.format.DateTimeFormatter;
import java.util.List;

@Slf4j
public class ExcelReportWriter implements AutoCloseable {

    private static final int ROW_ACCESS_WINDOW_SIZE = 200;
    private static final DateTimeFormatter DATE_FORMAT = DateTimeFormatter.ofPattern("dd.MM.yyyy");
    private static final String SHEET_NAME = "Production";

    private static final String[] HEADERS = {
            "Well", "Field", "Date", "Oil Volume, t", "Water Cut, %"
    };

    private final SXSSFWorkbook workbook;
    private final SXSSFSheet sheet;
    private final CellStyle headerStyle;
    private int currentRow = 0;

    public ExcelReportWriter() {
        this.workbook = new SXSSFWorkbook(ROW_ACCESS_WINDOW_SIZE);
        this.workbook.setCompressTempFiles(true);
        this.sheet = workbook.createSheet(SHEET_NAME);
        this.headerStyle = createHeaderStyle();
        writeHeader();
        setColumnWidths();
    }

    private void setColumnWidths() {
        sheet.setColumnWidth(0, 14 * 256);
        sheet.setColumnWidth(1, 32 * 256);
        sheet.setColumnWidth(2, 14 * 256);
        sheet.setColumnWidth(3, 18 * 256);
        sheet.setColumnWidth(4, 16 * 256);
    }

    private CellStyle createHeaderStyle() {
        CellStyle style = workbook.createCellStyle();
        var font = workbook.createFont();
        font.setBold(true);
        style.setFont(font);
        return style;
    }

    private void writeHeader() {
        Row row = sheet.createRow(currentRow++);
        for (int i = 0; i < HEADERS.length; i++) {
            Cell cell = row.createCell(i);
            cell.setCellValue(HEADERS[i]);
            cell.setCellStyle(headerStyle);
        }
    }

    public void appendBatch(List<ProductionRecord> batch) {
        for (ProductionRecord record : batch) {
            Row row = sheet.createRow(currentRow++);
            row.createCell(0).setCellValue(record.getWellCode());
            row.createCell(1).setCellValue(record.getFieldName());
            row.createCell(2).setCellValue(record.getMeasurementDate().format(DATE_FORMAT));
            row.createCell(3).setCellValue(record.getOilVolumeTons().doubleValue());
            row.createCell(4).setCellValue(record.getWaterCutPercent().doubleValue());
        }
    }

    public int dataRowCount() {
        return currentRow - 1;
    }

    public void writeTo(Path targetFile) throws IOException {
        try (OutputStream out = Files.newOutputStream(targetFile)) {
            workbook.write(out);
        }
    }

    @Override
    public void close() {
        try {
            workbook.dispose();
        } catch (Exception e) {
            log.warn("Failed to delete temporary POI files: {}", e.getMessage());
        } finally {
            try {
                workbook.close();
            } catch (IOException e) {
                log.warn("Failed to close workbook: {}", e.getMessage());
            }
        }
    }
}