package com.global.atm_blockchain;

import com.global.atm_blockchain.account.CurrencyCode;
import com.global.atm_blockchain.model.User;
import com.global.atm_blockchain.payment.PaymentType;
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
        User user = newUser("100", "1");
        User formula = newUser("=HYPERLINK(\"x\",\"y\")" + suffix(), "0", "0");
        pay(user, PaymentType.TRANSFER, CurrencyCode.USD, "12.50", formula.getUsername(), newKey());
        pay(user, PaymentType.WITHDRAW, CurrencyCode.ETH, "0.000000001", null, newKey());

        String[] lines = csv(user).split("\r\n");

        assertEquals("ID,Reference,Date,Type,Direction,Currency,Amount,Fee,Status,Counterparty,Blockchain_Hash",
                lines[0]);
        assertEquals(5, lines.length);
        assertTrue(lines[1].contains(",WITHDRAW,OUT,ETH,0.000000001,0.00,SUCCESS,"), lines[1]);
        String quoted = "\"'" + formula.getUsername().replace("\"", "\"\"") + "\"";
        assertTrue(lines[2].contains(",TRANSFER,OUT,USD,12.50,0.00,SUCCESS," + quoted + ","), lines[2]);
    }

    @Test
    void statementRunsOverSeveralPagesAndLabelsEachCurrency() throws Exception {
        User user = newUser("1000", "1");
        User friend = newUser("दोस्त-" + suffix() + "\n\tx", "0", "0");
        for (int i = 0; i < 70; i++) {
            pay(user, PaymentType.DEPOSIT, CurrencyCode.USD, "1", null, newKey());
        }
        pay(user, PaymentType.TRANSFER, CurrencyCode.USD, "2", friend.getUsername(), newKey());

        try (PDDocument document = Loader.loadPDF(download(user, "statement/pdf"))) {
            // 73 rows at 32 a page
            assertEquals(3, document.getNumberOfPages());
            String text = new PDFTextStripper().getText(document);
            assertEquals(70, text.split("\\+1\\.00 USD", -1).length - 1);
            assertTrue(text.contains("-2.00 USD"));
            assertTrue(text.contains("+1.00 ETH"));
            assertFalse(text.contains("1000.00 ETH"));
            assertTrue(text.contains("Page 3 of 3"));
        }
    }

    @Test
    void anEmptyStatementStillOpens() throws Exception {
        User user = newUser("0", "0");

        try (PDDocument document = Loader.loadPDF(download(user, "statement/pdf"))) {
            assertEquals(1, document.getNumberOfPages());
            assertTrue(new PDFTextStripper().getText(document).contains("No transactions."));
        }
    }

    @Test
    void receiptShowsTheCurrencyAndIsOnlyForItsOwner() throws Exception {
        User user = newUser("100", "0");
        User friend = newUser("0", "0");
        long id = pay(user, PaymentType.TRANSFER, CurrencyCode.USD, "7", friend.getUsername(), newKey())
                .transaction().id();

        try (PDDocument document = Loader.loadPDF(download(user, "receipt/pdf/" + id))) {
            String text = new PDFTextStripper().getText(document);
            assertTrue(text.contains("-7.00 USD"), text);
            assertTrue(text.contains(friend.getUsername()), text);
            assertFalse(text.contains("ETH"), text);
        }
        assertEquals(404, send(friend, get("/api/export/receipt/pdf/" + id)).getStatus());
    }
}
