package com.cdms.upload;


import com.cdms.entity.records.ProductSheet;
import com.cdms.entity.records.VietfulProduct;
import org.apache.poi.openxml4j.exceptions.OpenXML4JException;
import org.apache.poi.openxml4j.opc.OPCPackage;
import org.apache.poi.openxml4j.opc.PackageAccess;
import org.apache.poi.ss.usermodel.DataFormatter;
import org.apache.poi.ss.util.CellReference;
import org.apache.poi.xssf.eventusermodel.ReadOnlySharedStringsTable;
import org.apache.poi.xssf.eventusermodel.XSSFReader;
import org.apache.poi.xssf.eventusermodel.XSSFSheetXMLHandler;
import org.apache.poi.xssf.model.StylesTable;
import org.apache.poi.xssf.usermodel.XSSFComment;
import org.xml.sax.InputSource;
import org.xml.sax.SAXException;
import org.xml.sax.XMLReader;

import javax.xml.XMLConstants;
import javax.xml.parsers.ParserConfigurationException;
import javax.xml.parsers.SAXParserFactory;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Path;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;

/**
 * Streams the first sheet of an .xlsx file (POI SAX event model, constant memory) and hands rows to {@code sink} in
 * chunks. Rows that cannot be parsed are counted and described, they never abort the file.
 */
public final class ExcelProductReader {

    private static final int MAX_REPORTED_ERRORS = 20;

    public record Result(int rowsRead, int invalidRows, List<String> errors) {
    }

    private ExcelProductReader() {
    }

    /**
     * @throws IllegalArgumentException if the sheet has no header with the required columns
     */
    public static Result read(Path file, Instant defaultUpdatedAt, int chunkSize, Consumer<List<VietfulProduct>> sink)
            throws IOException, OpenXML4JException, SAXException {
        RowHandler handler = new RowHandler(defaultUpdatedAt, chunkSize, sink);
        try (OPCPackage pkg = OPCPackage.open(file.toFile(), PackageAccess.READ)) {
            XSSFReader reader = new XSSFReader(pkg);
            ReadOnlySharedStringsTable strings = new ReadOnlySharedStringsTable(pkg);
            StylesTable styles = reader.getStylesTable();
            XSSFReader.SheetIterator sheets = (XSSFReader.SheetIterator) reader.getSheetsData();
            if (!sheets.hasNext()) {
                throw new IllegalArgumentException("the workbook has no sheets");
            }
            try (InputStream sheet = sheets.next()) {
                XMLReader parser = newSecureXmlReader();
                parser.setContentHandler(new XSSFSheetXMLHandler(styles, strings, handler, new DataFormatter(), false));
                parser.parse(new InputSource(sheet));
            }
        }
        handler.flush();
        return new Result(handler.rowsRead, handler.invalidRows, handler.errors);
    }

    /** Namespace-aware SAX parser with DOCTYPE/entities disabled (XXE-safe); sheet XML never needs them. */
    private static XMLReader newSecureXmlReader() throws SAXException {
        try {
            SAXParserFactory factory = SAXParserFactory.newInstance();
            factory.setNamespaceAware(true);
            factory.setFeature(XMLConstants.FEATURE_SECURE_PROCESSING, true);
            factory.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true);
            return factory.newSAXParser().getXMLReader();
        } catch (ParserConfigurationException e) {
            throw new IllegalStateException("cannot create a secure XML parser", e);
        }
    }

    private static final class RowHandler implements XSSFSheetXMLHandler.SheetContentsHandler {

        private final Instant defaultUpdatedAt;
        private final int chunkSize;
        private final Consumer<List<VietfulProduct>> sink;
        private final Map<Integer, String> headers = new HashMap<>();
        private final Map<Integer, String> cells = new HashMap<>();
        private final List<VietfulProduct> chunk = new ArrayList<>();
        private final List<String> errors = new ArrayList<>();
        private boolean headerSeen;
        private int rowsRead;
        private int invalidRows;

        RowHandler(Instant defaultUpdatedAt, int chunkSize, Consumer<List<VietfulProduct>> sink) {
            this.defaultUpdatedAt = defaultUpdatedAt;
            this.chunkSize = Math.max(1, chunkSize);
            this.sink = sink;
        }

        @Override
        public void startRow(int rowNum) {
            cells.clear();
        }

        @Override
        public void cell(String cellReference, String formattedValue, XSSFComment comment) {
            if (cellReference != null && formattedValue != null) {
                cells.put((int) new CellReference(cellReference).getCol(), formattedValue);
            }
        }

        @Override
        public void endRow(int rowNum) {
            if (cells.isEmpty()) {
                return;
            }
            if (!headerSeen) {
                for (Map.Entry<Integer, String> e : cells.entrySet()) {
                    headers.put(e.getKey(), ProductSheet.normalizeHeader(e.getValue()));
                }
                headerSeen = true;
                if (!headers.containsValue("productid") || !headers.containsValue("sku")) {
                    throw new IllegalArgumentException("the header row must contain the columns 'product_id' and 'sku'");
                }
                return;
            }
            rowsRead++;
            Map<String, String> byName = new HashMap<>();
            for (Map.Entry<Integer, String> e : cells.entrySet()) {
                String header = headers.get(e.getKey());
                if (header != null) {
                    byName.put(header, e.getValue());
                }
            }
            try {
                chunk.add(ProductSheet.fromCells(byName, defaultUpdatedAt));
            } catch (IllegalArgumentException ex) {
                invalidRows++;
                if (errors.size() < MAX_REPORTED_ERRORS) {
                    errors.add("row " + (rowNum + 1) + ": " + ex.getMessage());
                }
            }
            if (chunk.size() >= chunkSize) {
                flush();
            }
        }

        public void headerFooter(String text, boolean isHeader, String tagName) {
            // not used
        }

        void flush() {
            if (!chunk.isEmpty()) {
                sink.accept(new ArrayList<>(chunk));
                chunk.clear();
            }
        }
    }
}
