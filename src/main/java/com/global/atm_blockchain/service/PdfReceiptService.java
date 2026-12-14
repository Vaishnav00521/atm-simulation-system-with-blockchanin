package com.global.atm_blockchain.service;

import com.global.atm_blockchain.payment.TransactionView;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.PDPageContentStream;
import org.apache.pdfbox.pdmodel.font.PDType1Font;
import org.apache.pdfbox.pdmodel.font.Standard14Fonts;
import org.springframework.stereotype.Service;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.List;

/**
 * PDF receipts and statements. The built-in PDF fonts only cover Western European
 * characters; anything else (such as a username in Devanagari) is printed as '?'.
 */
@Service
public class PdfReceiptService {

    private static final DateTimeFormatter DATE = 
            DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm 'UTC'").withZone(ZoneOffset.UTC);
    private static final float LEFT = 50;
    private static final float RIGHT = 562;
    private static final float ROW_HEIGHT = 18;
    private static final float FIRST_ROW = 660;
    static final int ROWS_PER_PAGE = 32;

    private static final float[] COLUMNS = {LEFT, 165, 235, 370, 440};
    private static final String[] HEADINGS = {"Date", "Type", "Amount", "Status", "Counterparty"};

    public byte[] generateReceipt(TransactionView tx) throws IOException {
        try (PDDocument document = new PDDocument()) {
            PDType1Font bold = new PDType1Font(Standard14Fonts.FontName.HELVETICA_BOLD);
            PDType1Font regular = new PDType1Font(Standard14Fonts.FontName.HELVETICA);
            PDPage page = new PDPage();
            document.addPage(page);

            try (PDPageContentStream content = new PDPageContentStream(document, page)) {
                text(content, bold, 24, LEFT, 720, "GLOBAL ATM");
                text(content, regular, 12, LEFT, 690, "Transaction Receipt");
                line(content, 670);

                String[][] details = {
                        {"Transaction ID", String.valueOf(tx.id())},
                        {"Reference", tx.reference()},
                        {"Date", DATE.format(tx.timestamp())},
                        {"Type", tx.type()},
                        {"Amount", signedAmount(tx)},
                        {"Status", tx.status()},
                        {"OUT".equals(tx.direction()) ? "To" : "From", tx.counterparty()},
                };
                float y = 640;
                for (String[] detail : details) {
                    if (detail[1] == null) {
                        continue;
                    }
                    text(content, bold, 12, LEFT, y, detail[0] + ":");
                    text(content, regular, 10, 170, y, detail[1]);
                    y -= 22;
                }
                line(content, y);
                text(content, regular, 10, LEFT, y - 20, "Keep this receipt for your records.");
            }
            return save(document);
        }
    }

    public byte[] generateStatement(List<TransactionView> transactions) throws IOException {
        try (PDDocument document = new PDDocument()) {
            PDType1Font bold = new PDType1Font(Standard14Fonts.FontName.HELVETICA_BOLD);
            PDType1Font regular = new PDType1Font(Standard14Fonts.FontName.HELVETICA);
            int pages = Math.max(1, Math.ceilDiv(transactions.size(), ROWS_PER_PAGE));

            for (int number = 0; number < pages; number++) {
                PDPage page = new PDPage();
                document.addPage(page);
                try (PDPageContentStream content = new PDPageContentStream(document, page)) {
                    text(content, bold, 18, LEFT, 720, "GLOBAL ATM - ACCOUNT STATEMENT");
                    for (int i = 0; i < HEADINGS.length; i++) {
                        text(content, bold, 10, COLUMNS[i], 685, HEADINGS[i]);
                    }
                    line(content, 678);

                    if (transactions.isEmpty()) {
                        text(content, regular, 10, LEFT, FIRST_ROW, "No transactions.");
                    }
                    int first = number * ROWS_PER_PAGE;
                    int end = Math.min(first + ROWS_PER_PAGE, transactions.size());
                    float y = FIRST_ROW;
                    for (TransactionView tx : transactions.subList(first, end)) {
                        row(content, regular, y, tx);
                        y -= ROW_HEIGHT;
                    }
                    text(content, regular, 9, RIGHT - 60, 40, "Page " + (number + 1) + " of " + pages);
                }
            }
            return save(document);
        }
    }

    private static void row(PDPageContentStream content, PDType1Font font, float y, TransactionView tx)
            throws IOException {
        String counterparty = tx.counterparty() == null ? "" : tx.counterparty();
        String[] cells = {
                DATE.format(tx.timestamp()),
                tx.type(),
                signedAmount(tx),
                tx.status(),
                counterparty.length() > 18 ? counterparty.substring(0, 18) + "..." : counterparty,
        };
        for (int i = 0; i < cells.length; i++) {
            text(content, font, 9, COLUMNS[i], y, cells[i]);
        }
    }

    private static String signedAmount(TransactionView tx) {
        String sign = "OUT".equals(tx.direction()) ? "-" : "+";
        return sign + tx.amount().toPlainString() + " " + tx.currency();
    }

    private static void text(PDPageContentStream content, PDType1Font font, float size, float x, float y,
                             String value) throws IOException {
        content.beginText();
        content.setFont(font, size);
        content.newLineAtOffset(x, y);
        content.showText(printable(font, value));
        content.endText();
    }

    /** showText throws on any character the font lacks, including line breaks. */
    private static String printable(PDType1Font font, String value) {
        if (value == null) {
            return "";
        }
        StringBuilder out = new StringBuilder(value.length());
        value.codePoints().forEach(codePoint -> {
            String character = Character.toString(codePoint);
            try {
                font.encode(character);
                out.append(Character.isISOControl(codePoint) ? "?" : character);
            } catch (IOException | IllegalArgumentException e) {
                out.append('?');
            }
        });
        return out.toString();
    }

    private static void line(PDPageContentStream content, float y) throws IOException {
        content.moveTo(LEFT, y);
        content.lineTo(RIGHT, y);
        content.stroke();
    }

    private static byte[] save(PDDocument document) throws IOException {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        document.save(bytes);
        return bytes.toByteArray();
    }
}
