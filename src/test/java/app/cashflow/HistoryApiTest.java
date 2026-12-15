package app.cashflow;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.servlet.http.Cookie;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import java.time.LocalDate;
import java.time.ZoneId;
import java.util.Map;
import java.util.concurrent.ThreadLocalRandom;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

/** How buyers have paid, the cash forecast, and the order of today's reminders. */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class HistoryApiTest {

    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;

    private final LocalDate today = LocalDate.now(ZoneId.of("Asia/Kolkata"));

    record User(String token, Cookie refresh) {}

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

    private User signIn() throws Exception {
        String phone = "9" + (100_000_000 + ThreadLocalRandom.current().nextInt(900_000_000));
        String ip = "10." + ThreadLocalRandom.current().nextInt(255) + "." + ThreadLocalRandom.current().nextInt(255) + ".1";
        String code = read(send(post("/api/auth/code").with(r -> {
            r.setRemoteAddr(ip);
            return r;
        }), Map.of("phone", phone), null)).get("devCode").asText();
        MvcResult verified = send(post("/api/auth/verify"), Map.of("phone", phone, "code", code), null);
        return new User(read(verified).get("accessToken").asText(), verified.getResponse().getCookie("cf_refresh"));
    }

    private long business(User user) throws Exception {
        return read(send(post("/api/businesses"), Map.of("legalName", "Sharma Fabricators",
                "udyamNumber", "UDYAM-MH-01-0000001", "udyamCategory", "MICRO", "activity", "MANUFACTURING",
                "upiId", "sharma@okbank"), user)).get("id").asLong();
    }

    private long buyer(User user, long business, String name) throws Exception {
        return read(send(post("/api/businesses/" + business + "/buyers"),
                Map.of("name", name, "phone", "98765 43210", "writtenAgreement", true, "paymentDays", 90,
                        "language", "en"), user)).get("id").asLong();
    }

    /** Delivered {@code daysAgo} days ago: the law caps its due date at 45 days after delivery. */
    private long invoice(User user, long business, long buyer, String number, int daysAgo) throws Exception {
        return read(send(post("/api/businesses/" + business + "/invoices"),
                Map.of("buyerId", buyer, "number", number, "invoiceDate", today.minusDays(daysAgo).toString(),
                        "subtotal", "1000.00", "tax", "180.00"), user)).get("id").asLong();
    }

    private long pay(User user, long business, long invoice, String amount, int daysAgo) throws Exception {
        return read(send(post("/api/businesses/" + business + "/invoices/" + invoice + "/payments")
                        .header("Idempotency-Key", "k-" + invoice + "-" + amount + "-" + daysAgo),
                Map.of("amount", amount, "receivedOn", today.minusDays(daysAgo).toString(), "method", "UPI"), user))
                .get("id").asLong();
    }

    private JsonNode buyerRow(User user, long business, long buyer) throws Exception {
        for (JsonNode row : read(send(get("/api/businesses/" + business + "/buyers"), null, user))) {
            if (row.get("id").asLong() == buyer) {
                return row;
            }
        }
        throw new AssertionError("no buyer " + buyer);
    }

    @Test
    void aBuyersRecordCountsOnlyInvoicesPaidInFullAndNotCancelledOrReversed() throws Exception {
        User owner = signIn();
        long b = business(owner);
        long buyer = buyer(owner, b, "Mehta Industries");

        // Due 55 days ago; paid 40 days ago: 15 days late
        pay(owner, b, invoice(owner, b, buyer, "L-1", 100), "1180.00", 40);
        // Due 155 days ago; paid 160 days ago: 5 days early
        pay(owner, b, invoice(owner, b, buyer, "E-1", 200), "1180.00", 160);
        // Part paid only
        pay(owner, b, invoice(owner, b, buyer, "P-1", 100), "500.00", 10);
        // Paid in full, then the payment was reversed
        long reversed = invoice(owner, b, buyer, "R-1", 100);
        long payment = pay(owner, b, reversed, "1180.00", 20);
        read(send(post("/api/businesses/" + b + "/invoices/" + reversed + "/payments/" + payment + "/reverse"), null, owner));
        // Cancelled (an invoice with money received cannot be cancelled, so none was paid)
        long cancelled = invoice(owner, b, buyer, "C-1", 100);
        read(send(post("/api/businesses/" + b + "/invoices/" + cancelled + "/cancel"), null, owner));

        JsonNode record = buyerRow(owner, b, buyer).get("paymentRecord");
        assertThat(record.get("paid").asInt()).isEqualTo(2);
        assertThat(record.get("rated").asInt()).isEqualTo(2);
        assertThat(record.get("late").asInt()).isEqualTo(1);
        assertThat(record.get("averageDaysLate").asInt()).isEqualTo(15);
        assertThat(record.get("typicalDelayDays").asInt()).isEqualTo(8);   // 15 over 2 invoices, rounded
        assertThat(record.get("recent")).hasSize(2);
        assertThat(record.get("recent").get(0).get("number").asText()).isEqualTo("L-1");
        assertThat(record.get("recent").get(0).get("daysLate").asInt()).isEqualTo(15);
        assertThat(record.get("recent").get(1).get("daysLate").asInt()).isZero();
    }

    @Test
    void aBuyerWithNoHistorySaysSoRatherThanShowingZeros() throws Exception {
        User owner = signIn();
        long b = business(owner);
        long buyer = buyer(owner, b, "New Buyer");
        invoice(owner, b, buyer, "N-1", 10);

        JsonNode record = buyerRow(owner, b, buyer).get("paymentRecord");
        assertThat(record.get("paid").asInt()).isZero();
        assertThat(record.get("averageDaysLate").isNull()).isTrue();
        assertThat(record.get("typicalDelayDays").isNull()).isTrue();
        assertThat(record.get("recent")).isEmpty();
    }

    @Test
    void anotherBusinessesPaymentsNeverShapeThisBusinessesRecordAndItsBuyersAreNotFound() throws Exception {
        User owner = signIn();
        User stranger = signIn();
        long mine = business(owner);
        long theirs = business(stranger);
        long buyerMine = buyer(owner, mine, "Same Name");
        long buyerTheirs = buyer(stranger, theirs, "Same Name");
        pay(stranger, theirs, invoice(stranger, theirs, buyerTheirs, "X-1", 100), "1180.00", 40);

        assertThat(buyerRow(owner, mine, buyerMine).get("paymentRecord").get("paid").asInt()).isZero();
        assertThat(send(get("/api/businesses/" + mine + "/buyers"), null, stranger).getResponse().getStatus()).isEqualTo(404);
        assertThat(send(get("/api/businesses/" + mine + "/forecast"), null, stranger).getResponse().getStatus()).isEqualTo(404);
        assertThat(send(get("/api/businesses/" + mine + "/forecast"), null, null).getResponse().getStatus()).isEqualTo(401);
    }

    @Test
    void theForecastPlacesEachOpenBalanceByDueDateAndTheBuyersUsualDelay() throws Exception {
        User owner = signIn();
        long b = business(owner);
        long late = buyer(owner, b, "Pays Late");
        long fresh = buyer(owner, b, "Fresh");
        // Pays 20 days late, every time
        pay(owner, b, invoice(owner, b, late, "H-1", 200), "1180.00", 135);
        // Open, delivered 40 days ago: due in 5 days, expected 20 days after that: the 25th day, week 4
        invoice(owner, b, late, "O-1", 40);
        // No history, delivered 40 days ago: due in 5 days, week 1
        invoice(owner, b, fresh, "O-2", 40);
        // No history, due 55 days ago: overdue, so the current week
        invoice(owner, b, fresh, "O-3", 100);

        JsonNode forecast = read(send(get("/api/businesses/" + b + "/forecast"), null, owner));
        assertThat(forecast.get("estimate").asBoolean()).isTrue();
        JsonNode weeks = forecast.get("weeks");
        assertThat(weeks).hasSize(12);
        assertThat(weeks.get(0).get("expected").decimalValue()).isEqualByComparingTo("2360.00");
        assertThat(weeks.get(0).get("withoutHistory").decimalValue()).isEqualByComparingTo("2360.00");
        assertThat(weeks.get(0).get("invoices").asInt()).isEqualTo(2);
        assertThat(weeks.get(3).get("expected").decimalValue()).isEqualByComparingTo("1180.00");
        assertThat(weeks.get(3).get("withoutHistory").decimalValue()).isEqualByComparingTo("0");
        assertThat(forecast.get("total").decimalValue()).isEqualByComparingTo("3540.00");
        assertThat(forecast.get("later").decimalValue()).isEqualByComparingTo("0");
    }

    @Test
    void todaysRemindersAskFirstThoseWhoMostOftenPayLateAndTheDashboardSaysWhichFeaturesAreOn() throws Exception {
        User owner = signIn();
        long b = business(owner);
        long punctual = buyer(owner, b, "Always Punctual");
        long laggard = buyer(owner, b, "Often Late");
        // Punctual: paid on the due day. Laggard: paid 30 days late
        pay(owner, b, invoice(owner, b, punctual, "G-1", 200), "1180.00", 155);
        pay(owner, b, invoice(owner, b, laggard, "G-2", 200), "1180.00", 125);
        // Both now owe an invoice that is overdue; the punctual buyer's is the more overdue
        invoice(owner, b, punctual, "D-1", 120);
        invoice(owner, b, laggard, "D-2", 70);

        JsonNode dashboard = read(send(get("/api/businesses/" + b + "/dashboard"), null, owner));
        JsonNode reminders = dashboard.get("reminders");
        assertThat(reminders).hasSize(2);
        assertThat(reminders.get(0).get("buyerName").asText()).isEqualTo("Often Late");
        assertThat(reminders.get(1).get("buyerName").asText()).isEqualTo("Always Punctual");
        assertThat(dashboard.get("features").get("paymentRecord").asBoolean()).isTrue();
        assertThat(dashboard.get("features").get("forecast").asBoolean()).isTrue();
        assertThat(dashboard.get("features").get("reminderPass").asBoolean()).isTrue();
    }

    @Test
    void preparingTheSameReminderAgainTheSameDayGivesTheOneAlreadyPreparedNotACopy() throws Exception {
        User owner = signIn();
        long b = business(owner);
        long invoice = invoice(owner, b, buyer(owner, b, "Mehta Industries"), "D-1", 100);
        String path = "/api/businesses/" + b + "/invoices/" + invoice + "/reminders";

        JsonNode first = read(send(post(path), Map.of("channel", "WHATSAPP"), owner));
        JsonNode again = read(send(post(path), Map.of("channel", "WHATSAPP"), owner));
        assertThat(again.get("id").asLong()).isEqualTo(first.get("id").asLong());
        assertThat(again.get("body").asText()).isEqualTo(first.get("body").asText());
        assertThat(again.get("link").asText()).isEqualTo(first.get("link").asText());
        // Another channel is another reminder
        JsonNode sms = read(send(post(path), Map.of("channel", "SMS"), owner));
        assertThat(sms.get("id").asLong()).isNotEqualTo(first.get("id").asLong());

        JsonNode detail = read(send(get("/api/businesses/" + b + "/invoices/" + invoice), null, owner));
        assertThat(detail.get("reminders")).hasSize(2);

        // Once it is marked sent, asking again prepares a new one
        read(send(post("/api/businesses/" + b + "/reminders/" + first.get("id").asLong() + "/sent"), null, owner));
        JsonNode next = read(send(post(path), Map.of("channel", "WHATSAPP"), owner));
        assertThat(next.get("id").asLong()).isNotEqualTo(first.get("id").asLong());
    }
}
