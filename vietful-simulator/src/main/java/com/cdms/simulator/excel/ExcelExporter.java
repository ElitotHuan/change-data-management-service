package com.cdms.simulator.excel;

import com.cdms.simulator.vietful.VietfulProduct;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.ss.usermodel.Sheet;
import org.apache.poi.xssf.streaming.SXSSFWorkbook;

import java.io.IOException;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.List;

public class ExcelExporter {
    /** Header row of the sheet, see "Excel contract" in the README. */
    public static final List<String> HEADERS = List.of("product_id", "sku", "partner_sku", "product_name", "asset_type",
            "has_serial", "has_expiration", "color", "size", "description", "is_active", "units", "created_at",
            "updated_at");

    private ExcelExporter() {
    }

    /** Creates a temporary file; the caller deletes it. */
    public static Path write(List<VietfulProduct> products) throws IOException {
        Path file = Files.createTempFile("vietful-export-", ".xlsx");
        try (SXSSFWorkbook workbook = new SXSSFWorkbook(200); OutputStream out = Files.newOutputStream(file)) {
            Sheet sheet = workbook.createSheet("products");
            Row header = sheet.createRow(0);
            for (int c = 0; c < HEADERS.size(); c++) {
                header.createCell(c).setCellValue(HEADERS.get(c));
            }
            int r = 1;
            for (VietfulProduct p : products) {
                Row row = sheet.createRow(r++);
                List<String> cells = cells(p);
                for (int c = 0; c < cells.size(); c++) {
                    if (cells.get(c) != null) {
                        row.createCell(c).setCellValue(cells.get(c));
                    }
                }
            }
            workbook.write(out);
            workbook.dispose();
        }
        return file;
    }

    /** Cell texts in {@link #HEADERS} order; null = empty cell. Timestamps are ISO-8601 text, units comma-separated. */
    static List<String> cells(VietfulProduct p) {
        return Arrays.asList(String.valueOf(p.productId()), p.sku(), p.partnerSku(), p.productName(), p.assetType(),
                bool(p.hasSerial()), bool(p.hasExpiration()), p.color(), p.size(), p.description(), bool(p.isActive()),
                p.units() == null ? null : String.join(",", p.units()),
                p.createdAt() == null ? null : p.createdAt().toString(),
                p.updatedAt() == null ? null : p.updatedAt().toString());
    }

    private static String bool(Boolean b) {
        return b == null ? null : b.toString();
    }
}
