package app.cashflow;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.servlet.http.Cookie;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.ss.usermodel.Workbook;
import org.apache.poi.ss.usermodel.WorkbookFactory;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.Map;
import java.util.concurrent.ThreadLocalRandom;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@ExtendWith(OutputCaptureExtension.class)
class ApiTest {

    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;

    private final LocalDate today = LocalDate.now(ZoneId.of("Asia/Kolkata"));

    record User(String token, Cookie refresh) {}

    static String phone() {
        return "9" + (100_000_000 + ThreadLocalRandom.current().nextInt(900_000_000));
    }

    /** Each caller gets its own address, so the per-address limit does not join tests together. */
    private static MockHttpServletRequestBuilder from(MockHttpServletRequestBuilder request) {
        String ip = "10." + ThreadLocalRandom.current().nextInt(255) + "." + ThreadLocalRandom.current().nextInt(255) + ".1";
        return request.with(r -> {
            r.setRemoteAddr(ip);
            return r;
        });
    }

    private MvcResult send(MockHttpServletRequestBuilder request, Object body, User user) throws Exception {
        if (body != null) {
            request.contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsBytes(body));
        }
        if (user != null) {
            request.header("Authorization", "Bearer " + user.token());
        }
        return mvc.perform(request).andReturn();
    }

    private JsonNode read(MvcResult result) throws Exception {
        assertThat(result.getResponse().getStatus()).as(result.getResponse().getContentAsString()).isEqualTo(200);
        String content = result.getResponse().getContentAsString();
        return content.isEmpty() ? null : json.readTree(content);
    }

    private static int status(MvcResult result) {
        return result.getResponse().getStatus();
    }

    @Test
    void signInsAndRefusalsLeaveARecordWithoutThePhoneNumber(CapturedOutput output) throws Exception {
        String phone = phone();
        signIn(phone);
        assertThat(status(send(from(post("/api/auth/verify")), Map.of("phone", phone, "code", "000000"), null)))
                .isEqualTo(401);

        assertThat(output).contains("signed in from ").contains("Sign-in refused from 10.")
                .doesNotContain(phone);
    }

    private User signIn(String phone) throws Exception {
        String code = read(send(from(post("/api/auth/code")), Map.of("phone", phone), null)).get("devCode").asText();
        MvcResult verified = send(post("/api/auth/verify"), Map.of("phone", phone, "code", code), null);
        return new User(read(verified).get("accessToken").asText(), verified.getResponse().getCookie("cf_refresh"));
    }

    private long business(User user, String activity) throws Exception {
        return read(send(post("/api/businesses"), Map.of("legalName", "Sharma Fabricators",
                "udyamNumber", "UDYAM-MH-01-0000001", "udyamCategory", "MICRO", "activity", activity,
                "upiId", "sharma@okbank"), user)).get("id").asLong();
    }

    private long buyer(User user, long business) throws Exception {
        return read(send(post("/api/businesses/" + business + "/buyers"),
                Map.of("name", "Mehta Industries", "phone", "98765 43210", "writtenAgreement", true,
                        "paymentDays", 90, "language", "hi"), user)).get("id").asLong();
    }

    private long invoice(User user, long business, long buyer, String number, LocalDate date) throws Exception {
        return read(send(post("/api/businesses/" + business + "/invoices"),
                Map.of("buyerId", buyer, "number", number, "invoiceDate", date.toString(),
                        "subtotal", "1000.00", "tax", "180.00"), user)).get("id").asLong();
    }

    @Test
    void aBusinessInvoicesRemindsAndRecordsPayment() throws Exception {
        User owner = signIn(phone());
        long business = business(owner, "MANUFACTURING");
        long buyer = buyer(owner, business);
        LocalDate delivered = today.minusDays(60);
        long id = invoice(owner, business, buyer, "INV-1", delivered);
        String base = "/api/businesses/" + business;

        JsonNode detail = read(send(get(base + "/invoices/" + id), null, owner));
        assertThat(detail.get("reason").asText()).isEqualTo("LAW_CAPPED");
        assertThat(detail.get("dueDate").asText()).isEqualTo(delivered.plusDays(45).toString());
        assertThat(detail.get("status").asText()).isEqualTo("OVERDUE");
        assertThat(detail.get("rulesConfirmed").asBoolean()).isFalse();

        JsonNode dashboard = read(send(get(base + "/dashboard"), null, owner));
        assertThat(dashboard.get("overdue").decimalValue()).isEqualByComparingTo("1180");
        assertThat(dashboard.get("reminders").get(0).get("step").asText()).isEqualTo("OVERDUE_15");

        JsonNode reminder = read(send(post(base + "/invoices/" + id + "/reminders"),
                Map.of("channel", "WHATSAPP"), owner));
        assertThat(reminder.get("link").asText()).startsWith("https://wa.me/919876543210?text=");
        // Unconfirmed rules are never quoted to a buyer
        assertThat(reminder.get("body").asText()).contains("INV-1", "₹1,180").doesNotContain("MSMED");
        assertThat(read(send(get(base + "/dashboard"), null, owner)).get("reminders")).hasSize(1);
        read(send(post(base + "/reminders/" + reminder.get("id").asLong() + "/sent"), null, owner));
        assertThat(read(send(get(base + "/dashboard"), null, owner)).get("reminders")).isEmpty();

        String payToken = detail.get("payLink").asText().replaceAll(".*/pay/", "");
        JsonNode page = read(send(get("/api/public/pay/" + payToken), null, null));
        assertThat(page.get("upiLink").asText()).startsWith("upi://pay?pa=sharma%40okbank").contains("am=1180.00");

        Map<String, Object> payment = Map.of("amount", "1000.00", "receivedOn", today.toString(), "method", "UPI");
        long first = read(send(post(base + "/invoices/" + id + "/payments").header("Idempotency-Key", "k1"),
                payment, owner)).get("id").asLong();
        long again = read(send(post(base + "/invoices/" + id + "/payments").header("Idempotency-Key", "k1"),
                payment, owner)).get("id").asLong();
        assertThat(again).isEqualTo(first);
        assertThat(status(send(post(base + "/invoices/" + id + "/payments").header("Idempotency-Key", "k2"),
                payment, owner))).as("more than is outstanding").isEqualTo(400);
        assertThat(status(send(post(base + "/invoices/" + id + "/cancel"), null, owner))).isEqualTo(400);
        assertThat(read(send(get(base + "/invoices/" + id), null, owner)).get("balance").decimalValue()).isEqualByComparingTo("180");

        read(send(post(base + "/invoices/" + id + "/payments/" + first + "/reverse"), null, owner));
        assertThat(read(send(get(base + "/invoices/" + id), null, owner)).get("balance").decimalValue()).isEqualByComparingTo("1180");
        assertThat(status(send(post(base + "/invoices"), Map.of("buyerId", buyer, "number", "INV-1",
                "invoiceDate", today.toString(), "subtotal", "1", "tax", "0"), owner))).isEqualTo(409);
        assertThat(read(send(get(base + "/export"), null, owner)).get("payments")).hasSize(1);
    }

    @Test
    void oneBusinessCanNeverTouchAnothers() throws Exception {
        User mine = signIn(phone());
        User theirs = signIn(phone());
        long a = business(mine, "SERVICES");
        long b = business(theirs, "SERVICES");
        long buyer = buyer(mine, a);
        long id = invoice(mine, a, buyer, "A-1", today.minusDays(3));

        for (String path : new String[] {"", "/dashboard", "/buyers", "/invoices", "/invoices/" + id, "/export"}) {
            assertThat(status(send(get("/api/businesses/" + a + path), null, theirs))).as(path).isEqualTo(404);
        }
        // Their own business address with my ids must not work either
        assertThat(status(send(get("/api/businesses/" + b + "/invoices/" + id), null, theirs))).isEqualTo(404);
        assertThat(status(send(put("/api/businesses/" + b + "/buyers/" + buyer), Map.of("name", "X"), theirs)))
                .isEqualTo(404);
        assertThat(status(send(post("/api/businesses/" + b + "/invoices"), Map.of("buyerId", buyer, "number", "B-1",
                "invoiceDate", today.toString(), "subtotal", "1", "tax", "0"), theirs))).isEqualTo(404);
        assertThat(status(send(post("/api/businesses/" + b + "/invoices/" + id + "/reminders"),
                Map.of("channel", "SMS"), theirs))).isEqualTo(404);
        assertThat(status(send(get("/api/businesses/" + a), null, null))).isEqualTo(401);
    }

    /** Every route that names a business or something in it, tried by those who may not use it. */
    @Test
    void noRouteServesAStrangerOrLetsAViewerChangeAnything() throws Exception {
        User owner = signIn(phone());
        User stranger = signIn(phone());
        String viewerPhone = phone();
        long a = business(owner, "SERVICES");
        long other = business(stranger, "SERVICES");
        read(send(post("/api/businesses/" + a + "/members"), Map.of("phone", viewerPhone, "role", "VIEWER"), owner));
        User viewer = signIn(viewerPhone);
        read(send(post("/api/businesses/" + a + "/accept"), null, viewer));
        long buyer = buyer(owner, a);
        long id = invoice(owner, a, buyer, "S-1", today.minusDays(100));
        long payment = read(send(post("/api/businesses/" + a + "/invoices/" + id + "/payments")
                .header("Idempotency-Key", "sweep-" + id), Map.of("amount", "10.00", "receivedOn", today.toString(),
                "method", "UPI"), owner)).get("id").asLong();
        long reminder = read(send(post("/api/businesses/" + a + "/invoices/" + id + "/reminders"),
                Map.of("channel", "SMS"), owner)).get("id").asLong();

        Map<String, Object> details = Map.of("legalName", "X", "udyamCategory", "MICRO", "activity", "SERVICES");
        Map<String, Object> aBuyer = Map.of("name", "X");
        Map<String, Object> anInvoice = Map.of("buyerId", buyer, "number", "S-9", "invoiceDate", today.toString(),
                "subtotal", "1", "tax", "0");
        Map<String, Object> paid = Map.of("amount", "1.00", "receivedOn", today.toString(), "method", "UPI");
        Map<String, Object> objection = Map.of("objectedOn", today.toString());
        record Call(java.util.function.Function<String, MockHttpServletRequestBuilder> how, String path, Object body,
                    boolean changes) {}
        String invoice = "/invoices/" + id;
        var calls = java.util.List.of(
                new Call(p -> get(p), "", null, false),
                new Call(p -> get(p), "/dashboard", null, false),
                new Call(p -> get(p), "/buyers", null, false),
                new Call(p -> get(p), "/invoices", null, false),
                new Call(p -> get(p), invoice, null, false),
                new Call(p -> get(p), "/reminders/due", null, false),
                new Call(p -> get(p), "/forecast", null, false),
                new Call(p -> get(p), "/members", null, true),
                new Call(p -> get(p), "/export", null, true),
                new Call(p -> put(p), "", details, true),
                new Call(p -> delete(p), "", Map.of("legalName", "Sharma Fabricators"), true),
                new Call(p -> post(p), "/members", Map.of("phone", phone(), "role", "OWNER"), true),
                new Call(p -> delete(p), "/members/1", null, true),
                new Call(p -> post(p), "/buyers", aBuyer, true),
                new Call(p -> put(p), "/buyers/" + buyer, aBuyer, true),
                new Call(p -> post(p), "/invoices", anInvoice, true),
                new Call(p -> post(p), invoice + "/cancel", null, true),
                new Call(p -> post(p), invoice + "/pay-link", null, true),
                new Call(p -> put(p), invoice + "/objection", objection, true),
                new Call(p -> post(p).header("Idempotency-Key", "no"), invoice + "/payments", paid, true),
                new Call(p -> post(p), invoice + "/payments/" + payment + "/reverse", null, true),
                new Call(p -> post(p), invoice + "/reminders", Map.of("channel", "SMS"), true),
                new Call(p -> post(p), "/reminders/" + reminder + "/sent", null, true));
        for (Call call : calls) {
            String path = "/api/businesses/" + a + call.path();
            assertThat(status(send(call.how().apply(path), call.body(), stranger)))
                    .as("stranger %s", path).isEqualTo(404);
            assertThat(status(send(call.how().apply(path), call.body(), null)))
                    .as("signed out %s", path).isEqualTo(401);
            if (call.changes()) {
                assertThat(status(send(call.how().apply(path), call.body(), viewer)))
                        .as("viewer %s", path).isEqualTo(403);
            }
        }
        // The same ids under their own business must not reach across either
        for (Call call : calls) {
            if (call.path().contains(invoice) || call.path().contains("/buyers/")
                    || call.path().contains("/reminders/" + reminder)) {
                String path = "/api/businesses/" + other + call.path();
                assertThat(status(send(call.how().apply(path), call.body(), stranger)))
                        .as("own business, foreign id %s", path).isEqualTo(404);
            }
        }
    }

    @Test
    void paymentsRecordedAtTheSameMomentCannotPassTheAmountOwed() throws Exception {
        User owner = signIn(phone());
        long b = business(owner, "SERVICES");
        long id = invoice(owner, b, buyer(owner, b), "P-1", today.minusDays(3));
        var start = new java.util.concurrent.CountDownLatch(1);
        var pool = java.util.concurrent.Executors.newFixedThreadPool(8);
        try {
            var answers = new java.util.ArrayList<java.util.concurrent.Future<Integer>>();
            for (int i = 0; i < 8; i++) {
                var request = post("/api/businesses/" + b + "/invoices/" + id + "/payments")
                        .header("Idempotency-Key", "together-" + id + "-" + i);
                answers.add(pool.submit(() -> {
                    start.await();
                    return status(send(request, Map.of("amount", "1180.00", "receivedOn", today.toString(),
                            "method", "UPI"), owner));
                }));
            }
            start.countDown();
            int accepted = 0;
            for (var answer : answers) {
                accepted += answer.get() == 200 ? 1 : 0;
            }
            assertThat(accepted).isEqualTo(1);
        } finally {
            pool.shutdown();
        }
    }

    @Test
    void twoOwnersLeavingAtTheSameMomentCannotLeaveABusinessWithoutOne() throws Exception {
        for (int round = 0; round < 10; round++) {
            String secondPhone = phone();
            User first = signIn(phone());
            long b = business(first, "SERVICES");
            read(send(post("/api/businesses/" + b + "/members"), Map.of("phone", secondPhone, "role", "OWNER"), first));
            User second = signIn(secondPhone);
            read(send(post("/api/businesses/" + b + "/accept"), null, second));
            var start = new java.util.concurrent.CountDownLatch(1);
            var pool = java.util.concurrent.Executors.newFixedThreadPool(2);
            try {
                var answers = new java.util.ArrayList<java.util.concurrent.Future<Integer>>();
                for (User owner : java.util.List.of(first, second)) {
                    var request = delete("/api/businesses/" + b + "/membership");
                    answers.add(pool.submit(() -> {
                        start.await();
                        return status(send(request, null, owner));
                    }));
                }
                start.countDown();
                int left = 0;
                for (var answer : answers) {
                    left += answer.get() == 200 ? 1 : 0;
                }
                assertThat(left).as("round %s", round).isEqualTo(1);
            } finally {
                pool.shutdown();
            }
        }
    }

    @Test
    void staffCannotChangeWhereMoneyGoes() throws Exception {
        String staffPhone = phone();
        User owner = signIn(phone());
        long id = business(owner, "SERVICES");
        read(send(post("/api/businesses/" + id + "/members"), Map.of("phone", staffPhone, "role", "STAFF"), owner));
        User staff = signIn(staffPhone);
        read(send(post("/api/businesses/" + id + "/accept"), null, staff));

        assertThat(status(send(put("/api/businesses/" + id), Map.of("legalName", "X", "udyamCategory", "MICRO",
                "activity", "SERVICES", "upiId", "thief@okbank"), staff))).isEqualTo(403);
        assertThat(status(send(get("/api/businesses/" + id + "/export"), null, staff))).isEqualTo(403);
        buyer(staff, id);
    }

    @Test
    void codesAreLimitedAndAStolenRefreshTokenEndsTheSession() throws Exception {
        String phone = phone();
        String code = read(send(from(post("/api/auth/code")), Map.of("phone", phone), null)).get("devCode").asText();
        String wrong = code.equals("000000") ? "000001" : "000000";
        for (int i = 0; i < 5; i++) {
            assertThat(status(send(post("/api/auth/verify"), Map.of("phone", phone, "code", wrong), null)))
                    .isEqualTo(401);
        }
        assertThat(status(send(post("/api/auth/verify"), Map.of("phone", phone, "code", code), null)))
                .as("the right code after five wrong ones").isEqualTo(401);
        send(from(post("/api/auth/code")), Map.of("phone", phone), null);
        send(from(post("/api/auth/code")), Map.of("phone", phone), null);
        assertThat(status(send(from(post("/api/auth/code")), Map.of("phone", phone), null))).isEqualTo(429);

        User user = signIn(phone());
        MockHttpServletRequestBuilder refresh = post("/api/auth/refresh").cookie(user.refresh())
                .header("X-Requested-With", "test");
        MvcResult renewed = send(refresh, null, null);
        assertThat(status(renewed)).isEqualTo(200);
        assertThat(status(send(post("/api/auth/refresh").cookie(user.refresh()), null, null)))
                .as("without the marker header").isEqualTo(401);
        // Within the grace period a repeat is treated as a second tab, not as theft
        assertThat(status(send(post("/api/auth/refresh").cookie(user.refresh())
                .header("X-Requested-With", "test"), null, null))).isEqualTo(409);
    }

    /** Asking all at once must not get past the limit, or one number could be flooded with texts. */
    @Test
    void theCodeLimitHoldsWhenRequestsArriveTogether() throws Exception {
        String phone = phone();
        var start = new java.util.concurrent.CountDownLatch(1);
        var pool = java.util.concurrent.Executors.newFixedThreadPool(12);
        try {
            var answers = new java.util.ArrayList<java.util.concurrent.Future<Integer>>();
            for (int i = 0; i < 12; i++) {
                var request = from(post("/api/auth/code"));
                answers.add(pool.submit(() -> {
                    start.await();
                    return status(send(request, Map.of("phone", phone), null));
                }));
            }
            start.countDown();
            int accepted = 0;
            for (var answer : answers) {
                accepted += answer.get() == 200 ? 1 : 0;
            }
            assertThat(accepted).isEqualTo(3);
        } finally {
            pool.shutdown();
        }
    }

    /** Being added to other people's businesses must not use up your own allowance. */
    @Test
    void othersCannotUseUpYourBusinessAllowance() throws Exception {
        String victimPhone = phone();
        for (int owners = 0; owners < 2; owners++) {
            User other = signIn(phone());
            for (int i = 0; i < 10; i++) {
                long theirs = business(other, "SERVICES");
                read(send(post("/api/businesses/" + theirs + "/members"),
                        Map.of("phone", victimPhone, "role", "VIEWER"), other));
            }
        }
        assertThat(business(signIn(victimPhone), "TRADING")).isPositive();
    }

    @Test
    void nobodyIsPutIntoABusinessWithoutSayingYes() throws Exception {
        String guestPhone = phone();
        User owner = signIn(phone());
        long id = business(owner, "SERVICES");
        read(send(post("/api/businesses/" + id + "/members"), Map.of("phone", guestPhone, "role", "STAFF"), owner));
        User guest = signIn(guestPhone);

        assertThat(status(send(get("/api/businesses/" + id), null, guest))).isEqualTo(404);
        assertThat(read(send(get("/api/businesses"), null, guest))).isEmpty();
        assertThat(read(send(get("/api/businesses/invitations"), null, guest))).hasSize(1);
        read(send(post("/api/businesses/" + id + "/accept"), null, guest));
        read(send(get("/api/businesses/" + id), null, guest));
        // And may leave again; the only owner may not
        read(send(delete("/api/businesses/" + id + "/membership"), null, guest));
        assertThat(status(send(get("/api/businesses/" + id), null, guest))).isEqualTo(404);
        assertThat(status(send(delete("/api/businesses/" + id + "/membership"), null, owner))).isEqualTo(400);
        assertThat(status(send(post("/api/businesses/" + id + "/accept"), null, signIn(phone())))).isEqualTo(404);
    }

    @Test
    void aPaymentLinkCanBeReplacedAndStopsWorking() throws Exception {
        User owner = signIn(phone());
        long b = business(owner, "SERVICES");
        long buyer = buyer(owner, b);
        String base = "/api/businesses/" + b + "/invoices/";
        long id = invoice(owner, b, buyer, "L-1", today.minusDays(100));
        String first = read(send(get(base + id), null, owner)).get("payLink").asText().replaceAll(".*/", "");

        read(send(post(base + id + "/pay-link"), null, owner));
        String second = read(send(get(base + id), null, owner)).get("payLink").asText().replaceAll(".*/", "");
        assertThat(second).isNotEqualTo(first);
        assertThat(status(send(get("/api/public/pay/" + first), null, null))).isEqualTo(404);
        read(send(get("/api/public/pay/" + second), null, null));

        // Paid long ago: the link has done its work
        read(send(post(base + id + "/payments").header("Idempotency-Key", "old-" + id), Map.of("amount", "1180.00",
                "receivedOn", today.minusDays(31).toString(), "method", "UPI"), owner));
        assertThat(status(send(get("/api/public/pay/" + second), null, null))).isEqualTo(404);

        long cancelled = invoice(owner, b, buyer, "L-2", today.minusDays(2));
        String third = read(send(get(base + cancelled), null, owner)).get("payLink").asText().replaceAll(".*/", "");
        read(send(post(base + cancelled + "/cancel"), null, owner));
        assertThat(status(send(get("/api/public/pay/" + third), null, null))).isEqualTo(404);
    }

    @Test
    void aBusinessAndAnAccountCanBeDeleted() throws Exception {
        String ownerPhone = phone();
        User owner = signIn(ownerPhone);
        long id = business(owner, "SERVICES");
        long buyer = buyer(owner, id);
        long invoice = invoice(owner, id, buyer, "D-1", today.minusDays(60));
        read(send(post("/api/businesses/" + id + "/invoices/" + invoice + "/reminders"), Map.of("channel", "SMS"), owner));

        assertThat(status(send(delete("/api/account"), null, owner))).as("still the only owner").isEqualTo(400);
        assertThat(status(send(delete("/api/businesses/" + id), Map.of("legalName", "wrong name"), owner))).isEqualTo(400);
        read(send(delete("/api/businesses/" + id), Map.of("legalName", "Sharma Fabricators"), owner));
        assertThat(status(send(get("/api/businesses/" + id), null, owner))).isEqualTo(404);

        read(send(delete("/api/account"), null, owner));
        assertThat(status(send(get("/api/businesses"), null, owner))).as("signed out").isEqualTo(401);
        // The number is free: signing in again is a new, empty account
        assertThat(read(send(get("/api/businesses"), null, signIn(ownerPhone)))).isEmpty();
    }

    /** The app's own template, filled in as a person would: a null leaves the cell empty. */
    private byte[] filled(Object[][] buyers, Object[][] invoices) throws Exception {
        byte[] template = mvc.perform(get("/api/public/import-template.xlsx")).andReturn()
                .getResponse().getContentAsByteArray();
        try (Workbook workbook = WorkbookFactory.create(new ByteArrayInputStream(template));
                ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            fill(workbook, "Buyers", buyers);
            fill(workbook, "Invoices", invoices);
            workbook.write(out);
            return out.toByteArray();
        }
    }

    private static void fill(Workbook workbook, String name, Object[][] rows) {
        for (int i = 0; i < rows.length; i++) {
            Row row = workbook.getSheet(name).createRow(i + 1);
            for (int c = 0; c < rows[i].length; c++) {
                Object value = rows[i][c];
                if (value instanceof String text) {
                    row.createCell(c).setCellValue(text);
                } else if (value instanceof Number number) {
                    row.createCell(c).setCellValue(number.doubleValue());
                } else if (value instanceof LocalDate date) {
                    var cell = row.createCell(c);
                    var style = workbook.createCellStyle();
                    style.setDataFormat((short) 14);
                    cell.setCellStyle(style);
                    cell.setCellValue(date);
                }
            }
        }
    }

    private MvcResult upload(User user, long business, byte[] file, boolean save) throws Exception {
        return mvc.perform(multipart("/api/businesses/" + business + "/import")
                .file(new MockMultipartFile("file", "data.xlsx", "application/octet-stream", file))
                .param("save", String.valueOf(save))
                .header("Authorization", "Bearer " + user.token())).andReturn();
    }

    @Test
    void aSpreadsheetIsPreviewedThenSavedOnce() throws Exception {
        User owner = signIn(phone());
        long business = business(owner, "MANUFACTURING");
        String base = "/api/businesses/" + business;
        LocalDate old = today.minusDays(60);
        byte[] file = filled(
                new Object[][] {{"Gupta Traders", 9812345678L, "27abcde1234f1z5", "Hindi", "Yes", 30}},
                new Object[][] {
                        // A date cell and numeric amounts, part paid
                        {"gupta  traders", "G-1", old, null, "Steel brackets", 10000, 1800.0000000002, 1800, today},
                        // The same things typed as text, day first
                        {"Gupta Traders", 1002, old.format(DateTimeFormatter.ofPattern("dd/MM/yyyy")), null, null,
                                "1,00,000", "₹ 18,000.50"},
                });

        JsonNode preview = read(upload(owner, business, file, false));
        assertThat(preview.get("saved").asBoolean()).isFalse();
        assertThat(preview.get("added").asInt()).as(preview.toString()).isEqualTo(3);
        assertThat(preview.get("problems").asInt()).isZero();
        assertThat(preview.get("outstanding").decimalValue()).isEqualByComparingTo("128000.50");
        assertThat(preview.get("rows").get(1).get("dueDate").asText()).isEqualTo(old.plusDays(30).toString());
        assertThat(read(send(get(base + "/buyers"), null, owner))).as("a preview saves nothing").isEmpty();
        assertThat(read(send(get(base + "/invoices"), null, owner))).isEmpty();

        assertThat(read(upload(owner, business, file, true)).get("added").asInt()).isEqualTo(3);
        JsonNode buyer = read(send(get(base + "/buyers"), null, owner)).get(0);
        assertThat(buyer.get("phone").asText()).isEqualTo("+919812345678");
        assertThat(buyer.get("gstin").asText()).isEqualTo("27ABCDE1234F1Z5");
        assertThat(buyer.get("language").asText()).isEqualTo("hi");
        JsonNode invoices = read(send(get(base + "/invoices"), null, owner));
        assertThat(invoices).hasSize(2);
        for (JsonNode invoice : invoices) {
            assertThat(invoice.get("invoiceDate").asText()).isEqualTo(old.toString());
            assertThat(invoice.get("balance").decimalValue()).isEqualByComparingTo(
                    invoice.get("number").asText().equals("G-1") ? "10000" : "118000.50");
        }
        assertThat(invoices.findValuesAsText("number")).containsExactlyInAnyOrder("G-1", "1002");

        JsonNode again = read(upload(owner, business, file, true));
        assertThat(again.get("added").asInt()).isZero();
        assertThat(again.get("existing").asInt()).isEqualTo(3);
        assertThat(read(send(get(base + "/invoices"), null, owner))).hasSize(2);
    }

    @Test
    void badRowsAreReportedAndLeaveNothingBehind() throws Exception {
        User owner = signIn(phone());
        long business = business(owner, "SERVICES");
        String base = "/api/businesses/" + business;
        LocalDate d = today.minusDays(10);
        byte[] file = filled(
                new Object[][] {{"Good Buyer"}, {"Bad Phone", "12345"}, {"good buyer"}, {null, "9812345678"}},
                new Object[][] {
                        {"Good Buyer", "OK-1", d, null, null, 500},
                        {"Bad Phone", "X-1", d, null, null, 500},
                        {"Nobody", "X-2", d, null, null, 500},
                        {"Good Buyer", "X-3", "31/02/2026", null, null, 500},
                        {"Good Buyer", "X-4", today.plusDays(1), null, null, 500},
                        {"Good Buyer", "X-5", d, null, null, "five hundred"},
                        {"Good Buyer", "X-6", d, null, null, 500, 0, 100},
                        {"Good Buyer", "X-7", d, null, null, 500, 0, 600, today},
                        {"Good Buyer", "X-8", d, null, null, -5},
                        {"Good Buyer", "OK-1", d, null, null, 500},
                });

        JsonNode report = read(upload(owner, business, file, true));
        assertThat(report.get("added").asInt()).as(report.toString()).isEqualTo(2);
        assertThat(report.get("problems").asInt()).isEqualTo(12);
        assertThat(report.toString()).contains("10-digit", "No buyer is called Nobody", "not a date",
                "not in the future", "not an amount", "Received on is missing", "more than the invoice total",
                "also on an earlier row", "Name is missing", "Fix this buyer's row");
        assertThat(read(send(get(base + "/buyers"), null, owner))).hasSize(1);
        assertThat(read(send(get(base + "/invoices"), null, owner))).hasSize(1);
        assertThat(read(send(get(base + "/export"), null, owner)).get("payments")).isEmpty();
    }

    @Test
    void onlyAReadableFileFromAnAllowedPersonIsImported() throws Exception {
        User owner = signIn(phone());
        User stranger = signIn(phone());
        String viewerPhone = phone();
        long business = business(owner, "SERVICES");
        read(send(post("/api/businesses/" + business + "/members"),
                Map.of("phone", viewerPhone, "role", "VIEWER"), owner));
        byte[] file = filled(new Object[][] {{"Someone"}}, new Object[0][]);
        User viewer = signIn(viewerPhone);
        read(send(post("/api/businesses/" + business + "/accept"), null, viewer));

        assertThat(status(upload(viewer, business, file, true))).isEqualTo(403);
        assertThat(status(upload(stranger, business, file, true))).isEqualTo(404);
        assertThat(status(upload(owner, business, "name,phone".getBytes(), true))).isEqualTo(400);
        assertThat(status(upload(owner, business, filled(new Object[0][], new Object[0][]), true)))
                .as("an unfilled template").isEqualTo(400);

        // A mistyped heading is pointed out, not dropped in silence
        try (Workbook workbook = WorkbookFactory.create(new ByteArrayInputStream(file));
                ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            workbook.getSheet("Buyers").getRow(0).getCell(1).setCellValue("Mobil");
            workbook.write(out);
            assertThat(read(upload(owner, business, out.toByteArray(), false)).get("ignoredColumns").toString())
                    .contains("Mobil");
        }
    }
}
