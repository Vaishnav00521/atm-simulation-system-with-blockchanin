package app.cashflow.excel;

import org.apache.poi.ss.usermodel.CellStyle;
import org.apache.poi.ss.usermodel.Font;
import org.apache.poi.ss.usermodel.Sheet;
import org.apache.poi.ss.usermodel.Workbook;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.List;

/** The empty workbook people fill in. Its data sheets hold only headings. */
final class Template {

    private static final String[][] HELP = {
            {"Fill one row for each buyer and each unpaid invoice.", "हर ग्राहक और हर बकाया इनवॉइस के लिए एक पंक्ति भरें।"},
            {"Do not rename the sheets or the headings.", "शीट या कॉलम के नाम न बदलें।"},
            {"Dates: DD/MM/YYYY, for example 05/10/2026.", "तारीख: DD/MM/YYYY, जैसे 05/10/2026।"},
            {"Buyers: only Name is needed. Written agreement: Yes or No. Language: English or Hindi.",
                    "ग्राहक: केवल Name ज़रूरी है। Written agreement: Yes या No। Language: English या Hindi।"},
            {"Invoices: the Buyer name must match a name on the Buyers sheet or one already in the app.",
                    "इनवॉइस: Buyer name, ग्राहक के नाम से मिलना चाहिए।"},
            {"If part of an invoice is paid, fill Amount received and Received on.",
                    "कुछ पैसा मिल चुका हो तो Amount received और Received on भरें।"},
    };

    static byte[] build() {
        try (Workbook workbook = new XSSFWorkbook(); ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            Font bold = workbook.createFont();
            bold.setBold(true);
            data(workbook, Columns.BUYERS, Columns.BUYER, bold);
            data(workbook, Columns.INVOICES, Columns.INVOICE, bold);
            Sheet help = workbook.createSheet("How to fill");
            for (int i = 0; i < HELP.length; i++) {
                var row = help.createRow(i);
                row.createCell(0).setCellValue(HELP[i][0]);
                row.createCell(1).setCellValue(HELP[i][1]);
            }
            help.setColumnWidth(0, 90 * 256);
            help.setColumnWidth(1, 80 * 256);
            workbook.write(out);
            return out.toByteArray();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private static void data(Workbook workbook, String name, List<Columns.Column> columns, Font bold) {
        Sheet sheet = workbook.createSheet(name);
        var headings = sheet.createRow(0);
        CellStyle heading = workbook.createCellStyle();
        heading.setFont(bold);
        for (int i = 0; i < columns.size(); i++) {
            Columns.Column column = columns.get(i);
            var cell = headings.createCell(i);
            cell.setCellValue(column.header());
            cell.setCellStyle(heading);
            // Text keeps leading zeros; dates show day first
            CellStyle style = workbook.createCellStyle();
            style.setDataFormat(workbook.createDataFormat().getFormat(switch (column.kind()) {
                case TEXT -> "@";
                case DATE -> "dd/mm/yyyy";
                case AMOUNT -> "0.00";
            }));
            sheet.setDefaultColumnStyle(i, style);
            sheet.setColumnWidth(i, 20 * 256);
        }
        sheet.createFreezePane(0, 1);
    }

    private Template() {}
}
