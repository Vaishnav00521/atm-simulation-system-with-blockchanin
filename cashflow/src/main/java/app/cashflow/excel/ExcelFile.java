package app.cashflow.excel;

import app.cashflow.common.ApiException;
import org.apache.poi.EncryptedDocumentException;
import org.apache.poi.openxml4j.util.ZipSecureFile;
import org.apache.poi.ss.usermodel.Cell;
import org.apache.poi.ss.usermodel.CellType;
import org.apache.poi.ss.usermodel.DataFormatter;
import org.apache.poi.ss.usermodel.DateUtil;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.ss.usermodel.Sheet;
import org.apache.poi.ss.usermodel.Workbook;
import org.apache.poi.ss.usermodel.WorkbookFactory;

import java.io.ByteArrayInputStream;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeFormatterBuilder;
import java.time.format.DateTimeParseException;
import java.time.format.ResolverStyle;
import java.time.temporal.ChronoField;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/** The two sheets of an uploaded workbook, as plain values. */
record ExcelFile(List<Line> buyers, List<Line> invoices, List<String> ignored) {

    static final int MAX_ROWS = 1000;

    static {
        // A small upload must not unpack into something huge
        ZipSecureFile.setMaxEntrySize(20_000_000);
        ZipSecureFile.setMaxTextSize(10_000_000);
    }

    private static final Object BROKEN = new Object();

    /** A cell: a String, BigDecimal, LocalDate or Boolean, and how Excel shows it. */
    record Value(Object raw, String shown) {}

    /** One filled row, numbered as Excel numbers it. */
    record Line(int number, Map<String, Value> cells) {

        /** For showing and naming; a broken cell reads as empty here and is reported by check(). */
        String text(String column) {
            Value v = cells.get(column);
            return v == null || v.raw() == BROKEN ? "" : v.shown().trim();
        }

        void check() {
            if (cells.values().stream().anyMatch(v -> v.raw() == BROKEN)) {
                throw ApiException.badRequest("A cell in this row shows an Excel error such as #REF!");
            }
        }

        BigDecimal amount(String column, String header) {
            Value v = cells.get(column);
            if (v == null) {
                return null;
            }
            if (v.raw() instanceof BigDecimal number) {
                // Formulas leave long tails such as 1800.0000000002; money stops at paise
                return number.setScale(2, RoundingMode.HALF_UP);
            }
            String text = v.shown().replaceAll("(?i)₹|rs\\.?|inr|/-|,|\\s", "");
            if (!text.matches("-?\\d{1,12}(\\.\\d{1,2})?")) {
                throw ApiException.badRequest(header + " is not an amount: " + v.shown());
            }
            return new BigDecimal(text).setScale(2, RoundingMode.UNNECESSARY);
        }

        LocalDate date(String column, String header) {
            Value v = cells.get(column);
            if (v == null) {
                return null;
            }
            if (v.raw() instanceof LocalDate date) {
                return date;
            }
            if (v.raw() instanceof String text) {
                for (DateTimeFormatter format : DATES) {
                    try {
                        return LocalDate.parse(text.trim(), format);
                    } catch (DateTimeParseException ignored) {
                        // try the next way of writing a date
                    }
                }
            }
            throw ApiException.badRequest(header + " is not a date (use DD/MM/YYYY): " + v.shown());
        }
    }

    // Day before month, as written in India
    private static final List<DateTimeFormatter> DATES = List.of(
            format("d/M/uuuu"), format("d-M-uuuu"), format("d.M.uuuu"), format("uuuu-M-d"),
            format("d-MMM-uuuu"), format("d MMM uuuu"),
            new DateTimeFormatterBuilder().parseCaseInsensitive().appendPattern("d-MMM-")
                    .appendValueReduced(ChronoField.YEAR, 2, 2, 2000)
                    .toFormatter(Locale.ENGLISH).withResolverStyle(ResolverStyle.STRICT));

    private static DateTimeFormatter format(String pattern) {
        return new DateTimeFormatterBuilder().parseCaseInsensitive().appendPattern(pattern)
                .toFormatter(Locale.ENGLISH).withResolverStyle(ResolverStyle.STRICT);
    }

    static ExcelFile read(byte[] bytes) {
        try (Workbook workbook = WorkbookFactory.create(new ByteArrayInputStream(bytes))) {
            Sheet buyers = sheet(workbook, Columns.BUYERS);
            Sheet invoices = sheet(workbook, Columns.INVOICES);
            if (buyers == null && invoices == null) {
                throw ApiException.badRequest(
                        "There is no sheet called Buyers or Invoices. Please fill in the template.");
            }
            List<String> ignored = new ArrayList<>();
            ExcelFile file = new ExcelFile(lines(buyers, Columns.BUYER, ignored),
                    lines(invoices, Columns.INVOICE, ignored), ignored);
            if (file.buyers().isEmpty() && file.invoices().isEmpty()) {
                throw ApiException.badRequest("The Buyers and Invoices sheets are empty");
            }
            return file;
        } catch (ApiException e) {
            throw e;
        } catch (EncryptedDocumentException e) {
            throw ApiException.badRequest("Remove the password from the file and try again");
        } catch (Exception e) {
            throw ApiException.badRequest("This is not an Excel file we can read. Save it as .xlsx and try again.");
        }
    }

    private static Sheet sheet(Workbook workbook, String name) {
        for (Sheet sheet : workbook) {
            if (sheet.getSheetName().trim().equalsIgnoreCase(name)) {
                return sheet;
            }
        }
        return null;
    }

    private static List<Line> lines(Sheet sheet, List<Columns.Column> columns, List<String> ignored) {
        if (sheet == null) {
            return List.of();
        }
        DataFormatter formatter = new DataFormatter(Locale.ENGLISH);
        Map<Integer, String> keys = new LinkedHashMap<>();
        Row first = sheet.getRow(0);
        if (first != null) {
            for (Cell cell : first) {
                Value heading = value(cell, formatter);
                if (heading == null) {
                    continue;
                }
                String key = heading.shown().toLowerCase(Locale.ROOT)
                        .replaceAll("\\(.*?\\)", "").replaceAll("[^a-z]", "");
                String column = Columns.ALIASES.getOrDefault(key, key);
                if (columns.stream().noneMatch(c -> c.key().equals(column))) {
                    // Said out loud: a mistyped heading would otherwise drop its column in silence
                    ignored.add(sheet.getSheetName() + ": " + heading.shown());
                } else if (keys.containsValue(column)) {
                    throw ApiException.badRequest(
                            "The " + sheet.getSheetName() + " sheet has two columns called " + heading.shown());
                } else {
                    keys.put(cell.getColumnIndex(), column);
                }
            }
        }

        List<Line> lines = new ArrayList<>();
        boolean anythingBelowTheHeadings = false;
        for (Row row : sheet) {
            if (row.getRowNum() == 0) {
                continue;
            }
            Map<String, Value> cells = new LinkedHashMap<>();
            for (Cell cell : row) {
                Value value = value(cell, formatter);
                if (value == null) {
                    continue;
                }
                anythingBelowTheHeadings = true;
                String key = keys.get(cell.getColumnIndex());
                if (key != null) {
                    cells.put(key, value);
                }
            }
            if (!cells.isEmpty()) {
                if (lines.size() == MAX_ROWS) {
                    throw ApiException.badRequest("Import at most " + MAX_ROWS + " rows a sheet; split the file");
                }
                lines.add(new Line(row.getRowNum() + 1, cells));
            }
        }
        for (Columns.Column column : columns) {
            if (anythingBelowTheHeadings && column.required() && !keys.containsValue(column.key())) {
                throw ApiException.badRequest("The " + sheet.getSheetName() + " sheet has no '" + column.header()
                        + "' column. Please use the template.");
            }
        }
        return lines;
    }

    private static Value value(Cell cell, DataFormatter formatter) {
        // For a formula, take the result Excel saved; nothing is calculated here
        CellType type = cell.getCellType() == CellType.FORMULA ? cell.getCachedFormulaResultType() : cell.getCellType();
        switch (type) {
            case STRING -> {
                String text = cell.getStringCellValue().trim();
                return text.isEmpty() ? null : new Value(text, text);
            }
            case NUMERIC -> {
                if (DateUtil.isCellDateFormatted(cell)) {
                    LocalDate date = cell.getLocalDateTimeCellValue().toLocalDate();
                    return new Value(date, date.toString());
                }
                double number = cell.getNumericCellValue();
                BigDecimal exact = BigDecimal.valueOf(number).stripTrailingZeros();
                String format = cell.getCellStyle().getDataFormatString();
                // A custom format such as 000123 is part of an invoice number; General and Text are not
                String shown = format == null || format.equals("General") || format.equals("@")
                        ? exact.toPlainString()
                        : formatter.formatRawCellContents(number, cell.getCellStyle().getDataFormat(), format).trim();
                return new Value(exact, shown);
            }
            case BOOLEAN -> {
                boolean yes = cell.getBooleanCellValue();
                return new Value(yes, yes ? "yes" : "no");
            }
            case ERROR -> {
                return new Value(BROKEN, "#ERROR");
            }
            default -> {
                return null;
            }
        }
    }
}
