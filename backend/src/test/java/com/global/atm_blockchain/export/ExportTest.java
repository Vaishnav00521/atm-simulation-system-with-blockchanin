package com.global.atm_blockchain.export;

import com.global.atm_blockchain.account.User;
import com.global.atm_blockchain.payment.PaymentType;
import com.global.atm_blockchain.support.ApiTestSupport;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.text.PDFTextStripper;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletResponse;

import java.nio.charset.StandardCharsets;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;

class ExportTest extends ApiTestSupport {

    private static String suffix() {
        return UUID.randomUUID().toString().substring(0, 6);
    }

    private String csv(User user) throws Exception {
        MockHttpServletResponse response = send(user, get("/api/export/transactions/csv"));
        assertEquals(200, response.getStatus());
        assertTrue(response.getContentType().startsWith("text/csv"), response.getContentType());
        return response.getContentAsString(StandardCharsets.UTF_8);
    }

    private byte[] download(User user, String path) throws Exception {
        MockHttpServletResponse response = send(user, get("/api/export/" + path));
        assertEquals(200, response.getStatus());
        return response.getContentAsByteArray();
    }

    @Test
    void csvNamesTheCurrencyAndEscapesWhatOtherUsersControl() throws Exception {
        User user = newUser("100");
        User formula = newNamedUser("=HYPERLINK(\"x\",\"y\")" + suffix(), "0");
        pay(user, PaymentType.TRANSFER, "12.50", formula.getUsername(), newKey());
        pay(user, PaymentType.WITHDRAW, "0.05", null, newKey());

        String[] lines = csv(user).split("\r\n");

        assertEquals("ID,Reference,Date,Type,Direction,Currency,Amount,Status,Counterparty", lines[0]);
        assertEquals(4, lines.length);
        assertTrue(lines[1].contains(",WITHDRAW,OUT,INR,0.05,SUCCESS,"), lines[1]);
        String quoted = "\"'" + formula.getUsername().replace("\"", "\"\"") + "\"";
        assertTrue(lines[2].endsWith(",TRANSFER,OUT,INR,12.50,SUCCESS," + quoted), lines[2]);

        // The same movement in the other person's export is money coming in
        String[] theirs = csv(formula).split("\r\n");
        assertTrue(theirs[1].endsWith(",TRANSFER,IN,INR,12.50,SUCCESS," + user.getUsername()), theirs[1]);
    }

    @Test
    void statementRunsOverSeveralPages() throws Exception {
        User user = newUser("1000");
        User friend = newNamedUser("दोस्त-" + suffix() + "\n\tx", "0");
        for (int i = 0; i < 70; i++) {
            pay(user, PaymentType.DEPOSIT, "1", null, newKey());
        }
        pay(user, PaymentType.TRANSFER, "2", friend.getUsername(), newKey());

        try (PDDocument document = Loader.loadPDF(download(user, "statement/pdf"))) {
            // 72 rows at 32 a page
            assertEquals(3, document.getNumberOfPages());
            String text = new PDFTextStripper().getText(document);
            assertEquals(70, text.split("\\+1\\.00 INR", -1).length - 1);
            assertTrue(text.contains("-2.00 INR"));
            assertTrue(text.contains("Page 3 of 3"));
        }
    }

    @Test
    void anEmptyStatementStillOpens() throws Exception {
        User user = newUser("0");

        try (PDDocument document = Loader.loadPDF(download(user, "statement/pdf"))) {
            assertEquals(1, document.getNumberOfPages());
            assertTrue(new PDFTextStripper().getText(document).contains("No transactions."));
        }
    }

    @Test
    void receiptIsOnlyForTheTwoSidesOfThePayment() throws Exception {
        User user = newUser("100");
        User friend = newUser("0");
        User stranger = newUser("0");
        long id = pay(user, PaymentType.TRANSFER, "7", friend.getUsername(), newKey()).transaction().id();

        try (PDDocument document = Loader.loadPDF(download(user, "receipt/pdf/" + id))) {
            String text = new PDFTextStripper().getText(document);
            assertTrue(text.contains("-7.00 INR"), text);
            assertTrue(text.contains(friend.getUsername()), text);
        }
        try (PDDocument document = Loader.loadPDF(download(friend, "receipt/pdf/" + id))) {
            assertTrue(new PDFTextStripper().getText(document).contains("+7.00 INR"));
        }
        assertEquals(404, send(stranger, get("/api/export/receipt/pdf/" + id)).getStatus());
    }
}
