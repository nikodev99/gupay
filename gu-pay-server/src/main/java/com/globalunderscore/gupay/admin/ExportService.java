package com.globalunderscore.gupay.admin;

import com.globalunderscore.gupay.platform.money.CurrencyRules;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.function.Function;
import org.apache.poi.ss.usermodel.Cell;
import org.apache.poi.ss.usermodel.CellStyle;
import org.apache.poi.ss.usermodel.Font;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.ss.usermodel.Sheet;
import org.apache.poi.xssf.streaming.SXSSFWorkbook;
import org.springframework.stereotype.Component;

/**
 * CSV and XLSX exports of the admin console. CSV follows the FMS convention for French spreadsheets: UTF-8 with BOM,
 * ";" separator, CRLF, dd/MM/yyyy HH:mm in the business zone, amounts in currency units with a decimal comma, and a
 * leading apostrophe on text starting with = + - @ (formula injection). XLSX: typed cells, frozen header, filters.
 */
@Component
public class ExportService {

    public enum Type { TEXT, AMOUNT, INSTANT, DATE, NUMBER }

    /** One column: header, type, value getter. AMOUNT columns read their currency from {@code currencyOf}. */
    public record Column<T>(String header, Type type, Function<T, Object> value) {
    }

    public record Table<T>(String sheetName, List<Column<T>> columns, List<T> rows, Function<T, String> currencyOf) {
    }

    private static final DateTimeFormatter DATE_TIME = DateTimeFormatter.ofPattern("dd/MM/yyyy HH:mm");
    private static final DateTimeFormatter DATE = DateTimeFormatter.ofPattern("dd/MM/yyyy");

    private final ZoneId zone = ZoneId.of("Africa/Brazzaville");

    public <T> byte[] csv(Table<T> table) {
        StringBuilder out = new StringBuilder("\uFEFF");
        out.append(String.join(";", table.columns().stream().map(c -> quote(c.header())).toList())).append("\r\n");
        for (T row : table.rows()) {
            StringBuilder line = new StringBuilder();
            for (int i = 0; i < table.columns().size(); i++) {
                Column<T> c = table.columns().get(i);
                line.append(i == 0 ? "" : ";").append(quote(text(c, row, table.currencyOf())));
            }
            out.append(line).append("\r\n");
        }
        return out.toString().getBytes(StandardCharsets.UTF_8);
    }

    public <T> byte[] xlsx(Table<T> table) {
        try (SXSSFWorkbook wb = new SXSSFWorkbook(200)) {
            Sheet sheet = wb.createSheet(table.sheetName());
            CellStyle header = wb.createCellStyle();
            Font bold = wb.createFont();
            bold.setBold(true);
            header.setFont(bold);
            CellStyle dateTime = wb.createCellStyle();
            dateTime.setDataFormat(wb.createDataFormat().getFormat("dd/mm/yyyy hh:mm"));
            CellStyle date = wb.createCellStyle();
            date.setDataFormat(wb.createDataFormat().getFormat("dd/mm/yyyy"));
            CellStyle integer = wb.createCellStyle();
            integer.setDataFormat(wb.createDataFormat().getFormat("#,##0"));
            CellStyle decimal = wb.createCellStyle();
            decimal.setDataFormat(wb.createDataFormat().getFormat("#,##0.00"));
            Row head = sheet.createRow(0);
            for (int i = 0; i < table.columns().size(); i++) {
                Cell cell = head.createCell(i);
                cell.setCellValue(table.columns().get(i).header());
                cell.setCellStyle(header);
            }
            int r = 1;
            for (T row : table.rows()) {
                Row line = sheet.createRow(r++);
                for (int i = 0; i < table.columns().size(); i++) {
                    Column<T> c = table.columns().get(i);
                    Object v = c.value().apply(row);
                    if (v == null) {
                        continue;
                    }
                    Cell cell = line.createCell(i);
                    switch (c.type()) {
                        case AMOUNT -> {
                            String currency = table.currencyOf().apply(row);
                            int exponent = CurrencyRules.exponent(currency);
                            cell.setCellValue(BigDecimal.valueOf(((Number) v).longValue(), exponent).doubleValue());
                            cell.setCellStyle(exponent == 0 ? integer : decimal);
                        }
                        case NUMBER -> {
                            cell.setCellValue(((Number) v).doubleValue());
                            cell.setCellStyle(integer);
                        }
                        case INSTANT -> {
                            cell.setCellValue(LocalDateTime.ofInstant((Instant) v, zone));
                            cell.setCellStyle(dateTime);
                        }
                        case DATE -> {
                            cell.setCellValue((LocalDate) v);
                            cell.setCellStyle(date);
                        }
                        case TEXT -> cell.setCellValue(String.valueOf(v));
                    }
                }
            }
            sheet.createFreezePane(0, 1);
            sheet.setAutoFilter(new org.apache.poi.ss.util.CellRangeAddress(0, Math.max(0, r - 1), 0, table.columns().size() - 1));
            ByteArrayOutputStream bytes = new ByteArrayOutputStream();
            wb.write(bytes);
            wb.dispose();
            return bytes.toByteArray();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private <T> String text(Column<T> c, T row, Function<T, String> currencyOf) {
        Object v = c.value().apply(row);
        if (v == null) {
            return "";
        }
        return switch (c.type()) {
            case AMOUNT -> {
                String currency = currencyOf.apply(row);
                yield BigDecimal.valueOf(((Number) v).longValue(), CurrencyRules.exponent(currency)).toPlainString().replace('.', ',');
            }
            case NUMBER -> String.valueOf(v);
            case INSTANT -> DATE_TIME.format(LocalDateTime.ofInstant((Instant) v, zone));
            case DATE -> DATE.format((LocalDate) v);
            case TEXT -> {
                String s = String.valueOf(v);
                yield !s.isEmpty() && "=+-@".indexOf(s.charAt(0)) >= 0 ? "'" + s : s;
            }
        };
    }

    private static String quote(String value) {
        if (value.contains(";") || value.contains("\"") || value.contains("\n") || value.contains("\r")) {
            return "\"" + value.replace("\"", "\"\"") + "\"";
        }
        return value;
    }
}
