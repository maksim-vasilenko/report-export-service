package com.otoil.reporting.export.unit.excel;

import com.otoil.reporting.export.domain.ProductionRecord;
import com.otoil.reporting.export.service.excel.ExcelReportWriter;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.FileInputStream;
import java.io.IOException;
import java.math.BigDecimal;
import java.nio.file.Path;
import java.time.LocalDate;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class ExcelReportWriterTest {

    @Test
    void appendBatch_writesHeaderAndDataRows(@TempDir Path tempDir) throws IOException {
        Path file = tempDir.resolve("report.xlsx");

        try (ExcelReportWriter writer = new ExcelReportWriter()) {
            writer.appendBatch(List.of(
                    record("W-1", "North-1", LocalDate.of(2026, 6, 1),
                            "120.500", "10.00"),
                    record("W-2", "North-1", LocalDate.of(2026, 6, 1),
                            "80.250", "12.50")
            ));
            assertThat(writer.dataRowCount()).isEqualTo(2);
            writer.writeTo(file);
        }

        try (var fis = new FileInputStream(file.toFile()); var workbook = new XSSFWorkbook(fis)) {
            var sheet = workbook.getSheetAt(0);

            Row header = sheet.getRow(0);
            assertThat(header.getCell(0).getStringCellValue()).isEqualTo("Well");

            Row firstDataRow = sheet.getRow(1);
            assertThat(firstDataRow.getCell(0).getStringCellValue()).isEqualTo("W-1");
            assertThat(firstDataRow.getCell(3).getNumericCellValue()).isEqualTo(120.5);

            assertThat(sheet.getLastRowNum()).isEqualTo(2);
        }
    }

    @Test
    void appendBatch_calledMultipleTimes_accumulatesRows(@TempDir Path tempDir) throws IOException {
        Path file = tempDir.resolve("report.xlsx");

        try (ExcelReportWriter writer = new ExcelReportWriter()) {
            writer.appendBatch(List.of(record("W-1", "North-1", LocalDate.of(2026, 6,
                    1), "1.000", "1.00")));
            writer.appendBatch(List.of(record("W-2", "North-1", LocalDate.of(2026, 6,
                    1), "2.000", "2.00")));

            assertThat(writer.dataRowCount()).isEqualTo(2);
            writer.writeTo(file);
        }
    }

    private ProductionRecord record(String wellCode, String field, LocalDate date, String oil, String water) {
        return ProductionRecord.builder()
                .wellCode(wellCode)
                .fieldName(field)
                .measurementDate(date)
                .oilVolumeTons(new BigDecimal(oil))
                .waterCutPercent(new BigDecimal(water))
                .build();
    }
}
