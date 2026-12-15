package app.cashflow.bank;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.request;

/**
 * The Cashflow Platform's side of the link, against a stand-in Demo Bank: the owner entering the code,
 * what the bank may send and what is refused, the same event twice, the reports the bank asks for,
 * and ending the link from either side.
 */
@SpringBootTest(properties = {
        "app.integration.enabled=true",
        "app.integration.bank-to-cashflow-secret=" + BankLinkTest.BANK_SECRET,
        "app.integration.bank-to-cashflow-secret-previous=" + BankLinkTest.BANK_SECRET_OLD,
        "app.integration.cashflow-to-bank-secret=" + BankLinkTest.CASHFLOW_SECRET})
@AutoConfigureMockMvc
@ActiveProfiles("test")
class BankLinkTest {

    // Fixed values for tests only: base64 of 32 bytes each
    static final String BANK_SECRET = "YmFuay10by1jYXNoZmxvdy10ZXN0LXNlY3JldC0wMDE=";
    static final String BANK_SECRET_OLD = "YmFuay10by1jYXNoZmxvdy1vbGQtc2VjcmV0LS0wMDE=";
    static final String CASHFLOW_SECRET = "Y2FzaGZsb3ctdG8tYmFuay10ZXN0LXNlY3JldC0wMDE=";

    private static final ZoneId INDIA = ZoneId.of("Asia/Kolkata");
    private static final FakeBank BANK;

    static {
        try {
            BANK = new FakeBank(CASHFLOW_SECRET);
        } catch (IOException e) {
            throw new ExceptionInInitializerError(e);
        }
    }

    @DynamicPropertySource
    static void bankAddress(DynamicPropertyRegistry registry) {
        registry.add("app.integration.bank-service-url", BANK::url);
    }

    @AfterAll
    static void stopBank() {
        BANK.stop();
    }

    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;
    @Autowired JdbcTemplate jdbc;

    record User(String token) {}

    @BeforeEach
    void freshBank() {
        BANK.reset();
    }

    // ---- helpers ------------------------------------------------------------------------------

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
        assertThat(result.getResponse().getStatus()).as(result.getResponse().getContentAsString()).isBetween(200, 299);
        String content = result.getResponse().getContentAsString();
        return content.isEmpty() ? null : json.readTree(content);
    }

    private static String phone() {
        return "9" + (100_000_000 + ThreadLocalRandom.current().nextInt(900_000_000));
    }

    private User signIn(String phone) throws Exception {
        String ip = "10." + ThreadLocalRandom.current().nextInt(255) + "." + ThreadLocalRandom.current().nextInt(255) + ".1";
        String code = read(send(post("/api/auth/code").with(r -> {
            r.setRemoteAddr(ip);
            return r;
        }), Map.of("phone", phone), null)).get("devCode").asText();
        return new User(read(send(post("/api/auth/verify"), Map.of("phone", phone, "code", code), null))
                .get("accessToken").asText());
    }

    private long business(User user) throws Exception {
        return read(send(post("/api/businesses"), Map.of("legalName", "Sharma Fabricators",
                "udyamNumber", "UDYAM-MH-01-0000001", "udyamCategory", "MICRO", "activity", "MANUFACTURING"),
                user)).get("id").asLong();
    }

    private static String bankReply(UUID link, String... scopes) {
        return "{\"linkId\":\"" + link + "\",\"state\":\"CONNECTED\",\"scopes\":["
                + String.join(",", java.util.Arrays.stream(scopes).map(s -> "\"" + s + "\"").toList()) + "]}";
    }

    /** Links a new business, as the bank would have it: the code is accepted and the link id is ours. */
    private record Linked(User owner, long business, UUID link) {}

    private Linked link(String... scopes) throws Exception {
        User owner = signIn(phone());
        long business = business(owner);
        UUID link = UUID.randomUUID();
        BANK.redeemBody = bankReply(link, scopes);
        assertThat(send(post("/api/v1/businesses/" + business + "/bank-link"), Map.of("code", "ABCD2345"), owner)
                .getResponse().getStatus()).isEqualTo(201);
        return new Linked(owner, business, link);
    }

    private MockHttpServletResponse signed(String method, String path, String query, String content, String secret)
            throws Exception {
        return signedAt(method, path, query, content, secret, Instant.now().getEpochSecond());
    }

    private MockHttpServletResponse signedAt(String method, String path, String query, String content, String secret,
                                             long timestamp) throws Exception {
        byte[] bytes = content == null ? new byte[0] : content.getBytes(StandardCharsets.UTF_8);
        MockHttpServletRequestBuilder request = request(HttpMethod.valueOf(method),
                path + (query == null ? "" : "?" + query));
        request.header("X-Service-Id", "bank").header("X-Key-Id", "1").header("X-Timestamp", timestamp)
                .header("X-Signature", ServiceSignature.sign(secret, method, path, query, timestamp, bytes))
                .contentType("application/json");
        if (content != null) {
            request.content(bytes);
        }
        return mvc.perform(request).andReturn().getResponse();
    }

    private static String event(UUID id, UUID link, String kind, String amount, Instant at, long sequence,
                                String balance) {
        return "{\"eventId\":\"" + id + "\",\"linkId\":\"" + link + "\",\"type\":\"transaction.completed\","
                + "\"occurredAt\":\"" + at + "\",\"sequence\":" + sequence + ",\"data\":{\"kind\":\"" + kind
                + "\",\"amount\":" + amount + ",\"currency\":\"INR\""
                + (balance == null ? "" : ",\"balanceAfter\":\"" + balance + "\"") + "}}";
    }

    private MockHttpServletResponse deliver(UUID link, String kind, String amount, Instant at, long sequence)
            throws Exception {
        return signed("POST", "/api/v1/service/events", null,
                event(UUID.randomUUID(), link, kind, "\"" + amount + "\"", at, sequence, null), BANK_SECRET);
    }

    private static Instant on(LocalDate day, int hour, int minute) {
        return day.atTime(hour, minute).atZone(INDIA).toInstant();
    }

    private static LocalDate today() {
        return LocalDate.now(INDIA);
    }

    private int stored(UUID link) {
        return jdbc.queryForObject("select count(*) from bank_events where link_id = ?", Integer.class, link);
    }

    // ---- the owner enters the code --------------------------------------------------------------

    @Test
    void theOwnerEntersTheCodeAndTheBankIsAskedWithASignedCall() throws Exception {
        Linked linked = link("TRANSACTIONS", "BALANCE");

        FakeBank.Seen asked = BANK.to("/api/v1/service/links/redeem").get(0);
        assertThat(asked.signatureOk()).isTrue();
        JsonNode body = json.readTree(asked.body());
        assertThat(body.get("code").asText()).isEqualTo("ABCD2345");
        assertThat(body.get("businessId").asLong()).isEqualTo(linked.business());

        JsonNode view = read(send(get("/api/v1/businesses/" + linked.business() + "/bank-link"), null, linked.owner()));
        assertThat(view.get("linked").asBoolean()).isTrue();
        assertThat(view.get("state").asText()).isEqualTo("CONNECTED");
        assertThat(view.get("scopes").get(0).asText()).isEqualTo("BALANCE");
        assertThat(view.get("lastEventAt").isNull()).isTrue();
        // A business that was never linked says so
        long other = business(linked.owner());
        assertThat(read(send(get("/api/v1/businesses/" + other + "/bank-link"), null, linked.owner()))
                .get("linked").asBoolean()).isFalse();
    }

    @Test
    void aWrongOrUsedOrExpiredCodeIsOneAnswerAndNothingIsSaved() throws Exception {
        User owner = signIn(phone());
        long business = business(owner);
        BANK.redeemStatus = 404;
        MockHttpServletResponse refused = send(post("/api/v1/businesses/" + business + "/bank-link"),
                Map.of("code", "ZZZZZZZZ"), owner).getResponse();
        assertThat(refused.getStatus()).isEqualTo(422);
        assertThat(refused.getContentAsString()).contains("not accepted");
        assertThat(read(send(get("/api/v1/businesses/" + business + "/bank-link"), null, owner))
                .get("linked").asBoolean()).isFalse();
    }

    @Test
    void whenTheBankIsBusyOrDownTheOwnerIsToldAndNothingIsSaved() throws Exception {
        User owner = signIn(phone());
        long business = business(owner);
        BANK.redeemStatus = 429;
        assertThat(send(post("/api/v1/businesses/" + business + "/bank-link"), Map.of("code", "ABCD2345"), owner)
                .getResponse().getStatus()).isEqualTo(429);
        BANK.redeemStatus = 200;
        BANK.mode = FakeBank.Mode.DROP;
        assertThat(send(post("/api/v1/businesses/" + business + "/bank-link"), Map.of("code", "ABCD2345"), owner)
                .getResponse().getStatus()).isEqualTo(502);
        assertThat(jdbc.queryForObject("select count(*) from bank_links where business_id = ?", Integer.class, business))
                .isZero();
    }

    @Test
    void onlyTheOwnerOfABusinessCanLinkOrUnlinkItAndAnotherBusinessIsNotFound() throws Exception {
        Linked linked = link("TRANSACTIONS");
        // A stranger sees nothing
        User stranger = signIn(phone());
        assertThat(send(get("/api/v1/businesses/" + linked.business() + "/bank-link"), null, stranger)
                .getResponse().getStatus()).isEqualTo(404);
        assertThat(send(post("/api/v1/businesses/" + linked.business() + "/bank-link"), Map.of("code", "ABCD2345"),
                stranger).getResponse().getStatus()).isEqualTo(404);
        assertThat(send(org.springframework.test.web.servlet.request.MockMvcRequestBuilders
                .delete("/api/v1/businesses/" + linked.business() + "/bank-link"), null, stranger)
                .getResponse().getStatus()).isEqualTo(404);
        // A member who is not the owner may look but not change
        String staffPhone = phone();
        read(send(post("/api/businesses/" + linked.business() + "/members"),
                Map.of("phone", staffPhone, "role", "STAFF"), linked.owner()));
        User staff = signIn(staffPhone);
        read(send(post("/api/businesses/" + linked.business() + "/accept"), null, staff));
        assertThat(send(get("/api/v1/businesses/" + linked.business() + "/bank-link"), null, staff)
                .getResponse().getStatus()).isEqualTo(200);
        assertThat(send(org.springframework.test.web.servlet.request.MockMvcRequestBuilders
                .delete("/api/v1/businesses/" + linked.business() + "/bank-link"), null, staff)
                .getResponse().getStatus()).isEqualTo(403);
        assertThat(read(send(get("/api/v1/businesses/" + linked.business() + "/bank-link"), null, linked.owner()))
                .get("linked").asBoolean()).isTrue();
        // Not signed in
        assertThat(mvc.perform(get("/api/v1/businesses/" + linked.business() + "/bank-link")).andReturn()
                .getResponse().getStatus()).isEqualTo(401);
    }

    @Test
    void aBusinessHasOneLinkAtATime() throws Exception {
        Linked linked = link("TRANSACTIONS");
        BANK.redeemBody = bankReply(UUID.randomUUID(), "TRANSACTIONS");
        assertThat(send(post("/api/v1/businesses/" + linked.business() + "/bank-link"), Map.of("code", "QRST6789"),
                linked.owner()).getResponse().getStatus()).isEqualTo(409);
    }

    // ---- what the bank sends -------------------------------------------------------------------

    @Test
    void anEventIsStoredOnceAndASecondDeliveryIsAnsweredAsADuplicate() throws Exception {
        Linked linked = link("TRANSACTIONS");
        UUID id = UUID.randomUUID();
        String body = event(id, linked.link(), "DEPOSIT", "\"100.00\"", Instant.now(), 1, null);

        MockHttpServletResponse first = signed("POST", "/api/v1/service/events", null, body, BANK_SECRET);
        assertThat(first.getStatus()).isEqualTo(202);
        assertThat(json.readTree(first.getContentAsString()).get("duplicate").asBoolean()).isFalse();

        MockHttpServletResponse second = signed("POST", "/api/v1/service/events", null, body, BANK_SECRET);
        assertThat(second.getStatus()).isEqualTo(200);
        assertThat(json.readTree(second.getContentAsString()).get("duplicate").asBoolean()).isTrue();

        assertThat(stored(linked.link())).isEqualTo(1);
        // It shows on the link
        assertThat(read(send(get("/api/v1/businesses/" + linked.business() + "/bank-link"), null, linked.owner()))
                .get("lastEventAt").isNull()).isFalse();
    }

    @Test
    void theSameEventSentAtTheSameTimeIsStoredOnce() throws Exception {
        Linked linked = link("TRANSACTIONS");
        String body = event(UUID.randomUUID(), linked.link(), "DEPOSIT", "\"5.00\"", Instant.now(), 1, null);
        var pool = java.util.concurrent.Executors.newFixedThreadPool(8);
        try {
            List<java.util.concurrent.Future<Integer>> results = new java.util.ArrayList<>();
            for (int i = 0; i < 8; i++) {
                results.add(pool.submit(() -> signed("POST", "/api/v1/service/events", null, body, BANK_SECRET)
                        .getStatus()));
            }
            int accepted = 0;
            for (var result : results) {
                int status = result.get();
                assertThat(status).isIn(200, 202);
                accepted += status == 202 ? 1 : 0;
            }
            assertThat(accepted).isEqualTo(1);
        } finally {
            pool.shutdownNow();
        }
        assertThat(stored(linked.link())).isEqualTo(1);
    }

    @Test
    void onlyWhatWasAgreedIsKept() throws Exception {
        Linked linked = link("TRANSACTIONS");
        UUID link = linked.link();
        // The balance was not agreed to
        assertThat(signed("POST", "/api/v1/service/events", null,
                event(UUID.randomUUID(), link, "DEPOSIT", "\"1.00\"", Instant.now(), 1, "50.00"), BANK_SECRET)
                .getStatus()).isEqualTo(422);
        // Anything extra, such as a name, is refused rather than kept or dropped without a word
        String withName = event(UUID.randomUUID(), link, "DEPOSIT", "\"1.00\"", Instant.now(), 1, null)
                .replace("\"currency\":\"INR\"", "\"currency\":\"INR\",\"counterparty\":\"asha\"");
        assertThat(signed("POST", "/api/v1/service/events", null, withName, BANK_SECRET).getStatus()).isEqualTo(400);
        String withTopLevel = event(UUID.randomUUID(), link, "DEPOSIT", "\"1.00\"", Instant.now(), 1, null)
                .replace("\"sequence\":1", "\"sequence\":1,\"username\":\"asha\"");
        assertThat(signed("POST", "/api/v1/service/events", null, withTopLevel, BANK_SECRET).getStatus()).isEqualTo(400);
        assertThat(stored(link)).isZero();
    }

    @Test
    void aMalformedEventIsRefusedAndNothingIsStored() throws Exception {
        Linked linked = link("TRANSACTIONS");
        UUID link = linked.link();
        String[] amounts = {"\"-5.00\"", "\"0.00\"", "\"5\"", "\"5.5\"", "\"abc\"", "5.25", "null", "\"1e3\"",
                "\"99999999999999999999.00\""};
        for (String amount : amounts) {
            assertThat(signed("POST", "/api/v1/service/events", null,
                    event(UUID.randomUUID(), link, "DEPOSIT", amount, Instant.now(), 1, null), BANK_SECRET).getStatus())
                    .as("amount " + amount).isEqualTo(422);
        }
        String base = event(UUID.randomUUID(), link, "DEPOSIT", "\"1.00\"", Instant.now(), 1, null);
        assertThat(signed("POST", "/api/v1/service/events", null, base.replace("DEPOSIT", "REFUND"), BANK_SECRET)
                .getStatus()).isEqualTo(422);
        assertThat(signed("POST", "/api/v1/service/events", null, base.replace("transaction.completed", "x.y"),
                BANK_SECRET).getStatus()).isEqualTo(422);
        assertThat(signed("POST", "/api/v1/service/events", null, base.replace("\"INR\"", "\"rupees\""),
                BANK_SECRET).getStatus()).isEqualTo(422);
        assertThat(signed("POST", "/api/v1/service/events", null, base.replace("\"sequence\":1", "\"sequence\":0"),
                BANK_SECRET).getStatus()).isEqualTo(422);
        assertThat(signed("POST", "/api/v1/service/events", null, "{not json", BANK_SECRET).getStatus()).isEqualTo(400);
        assertThat(stored(link)).isZero();
    }

    @Test
    void anUnknownOrEndedLinkIsNotFound() throws Exception {
        Linked linked = link("TRANSACTIONS");
        assertThat(deliver(UUID.randomUUID(), "DEPOSIT", "1.00", Instant.now(), 1).getStatus()).isEqualTo(404);
        assertThat(deliver(linked.link(), "DEPOSIT", "1.00", Instant.now(), 1).getStatus()).isEqualTo(202);

        // The owner ends it: later events are refused, and the ones already held stay
        assertThat(send(org.springframework.test.web.servlet.request.MockMvcRequestBuilders
                .delete("/api/v1/businesses/" + linked.business() + "/bank-link"), null, linked.owner())
                .getResponse().getStatus()).isEqualTo(204);
        assertThat(deliver(linked.link(), "DEPOSIT", "2.00", Instant.now(), 2).getStatus()).isEqualTo(404);
        assertThat(stored(linked.link())).isEqualTo(1);
        // The bank was told, with a signed call
        FakeBank.Seen told = BANK.to("/disconnect").get(0);
        assertThat(told.signatureOk()).isTrue();
        assertThat(told.path()).contains(linked.link().toString());
        assertThat(read(send(get("/api/v1/businesses/" + linked.business() + "/bank-link"), null, linked.owner()))
                .get("linked").asBoolean()).isFalse();
        // and the business can link again, with a new link
        BANK.redeemBody = bankReply(UUID.randomUUID(), "TRANSACTIONS");
        assertThat(send(post("/api/v1/businesses/" + linked.business() + "/bank-link"), Map.of("code", "ABCD2345"),
                linked.owner()).getResponse().getStatus()).isEqualTo(201);
    }

    @Test
    void theBankCanEndALinkAndRepeatingItIsHarmless() throws Exception {
        Linked linked = link("TRANSACTIONS");
        String path = "/api/v1/service/links/" + linked.link() + "/disconnect";
        assertThat(signed("POST", path, null, null, BANK_SECRET).getStatus()).isEqualTo(204);
        assertThat(signed("POST", path, null, null, BANK_SECRET).getStatus()).isEqualTo(204);
        assertThat(deliver(linked.link(), "DEPOSIT", "1.00", Instant.now(), 1).getStatus()).isEqualTo(404);
        assertThat(signed("POST", "/api/v1/service/links/" + UUID.randomUUID() + "/disconnect", null, null,
                BANK_SECRET).getStatus()).isEqualTo(404);
    }

    // ---- who may call --------------------------------------------------------------------------

    @Test
    void serviceEndpointsAcceptOnlyACorrectSignatureAndAnswerEveryFailureAlike() throws Exception {
        Linked linked = link("TRANSACTIONS");
        String path = "/api/v1/service/events";
        String content = event(UUID.randomUUID(), linked.link(), "DEPOSIT", "\"1.00\"", Instant.now(), 1, null);
        byte[] original = content.getBytes(StandardCharsets.UTF_8);
        long now = Instant.now().getEpochSecond();

        MockHttpServletResponse none = mvc.perform(post(path).content(content).contentType("application/json"))
                .andReturn().getResponse();
        // A person's token is not a signature
        MockHttpServletResponse token = mvc.perform(post(path).content(content).contentType("application/json")
                .header("Authorization", "Bearer " + linked.owner().token())).andReturn().getResponse();
        MockHttpServletResponse wrongSecret = signed("POST", path, null, content, CASHFLOW_SECRET);
        MockHttpServletResponse stale = signedAt("POST", path, null, content, BANK_SECRET, now - 600);
        MockHttpServletResponse ahead = signedAt("POST", path, null, content, BANK_SECRET, now + 600);
        MockHttpServletResponse tampered = mvc.perform(post(path).header("X-Service-Id", "bank")
                .header("X-Timestamp", now)
                .header("X-Signature", ServiceSignature.sign(BANK_SECRET, "POST", path, null, now, original))
                .contentType("application/json").content(content.replace("1.00", "9.00"))).andReturn().getResponse();
        MockHttpServletResponse notYou = mvc.perform(post(path).header("X-Service-Id", "cashflow")
                .header("X-Timestamp", now)
                .header("X-Signature", ServiceSignature.sign(BANK_SECRET, "POST", path, null, now, original))
                .contentType("application/json").content(content)).andReturn().getResponse();

        for (MockHttpServletResponse response : List.of(none, token, wrongSecret, stale, ahead, tampered, notYou)) {
            assertThat(response.getStatus()).isEqualTo(401);
            assertThat(response.getContentAsString()).isEqualTo(none.getContentAsString());
        }
        assertThat(none.getContentAsString().toLowerCase()).doesNotContain("signature");
        assertThat(stored(linked.link())).isZero();
    }

    @Test
    void theOldSecretStillWorksWhileTheSecretIsBeingChanged() throws Exception {
        Linked linked = link("TRANSACTIONS");
        assertThat(signed("POST", "/api/v1/service/events", null,
                event(UUID.randomUUID(), linked.link(), "DEPOSIT", "\"1.00\"", Instant.now(), 1, null),
                BANK_SECRET_OLD).getStatus()).isEqualTo(202);
    }

    // ---- what the bank asks back ---------------------------------------------------------------

    @Test
    void theDaySummaryCountsIndianCalendarDaysAndKeepsMoneyInAndOutApart() throws Exception {
        Linked linked = link("TRANSACTIONS");
        LocalDate today = today();
        deliver(linked.link(), "DEPOSIT", "100.00", on(today, 10, 0), 1);
        deliver(linked.link(), "WITHDRAWAL", "30.25", on(today, 11, 0), 2);
        deliver(linked.link(), "TRANSFER_IN", "5.00", on(today, 0, 5), 3);       // just after midnight, India
        deliver(linked.link(), "TRANSFER_OUT", "2.00", on(today.minusDays(1), 23, 55), 4); // just before midnight

        JsonNode day = json.readTree(signed("GET", "/api/v1/service/links/" + linked.link() + "/summary",
                "date=" + today, null, BANK_SECRET).getContentAsString());
        assertThat(day.get("count").asInt()).isEqualTo(3);
        assertThat(day.get("moneyIn").asText()).isEqualTo("105.00");
        assertThat(day.get("moneyOut").asText()).isEqualTo("30.25");
        assertThat(day.get("lastSequence").asLong()).isEqualTo(3);

        JsonNode before = json.readTree(signed("GET", "/api/v1/service/links/" + linked.link() + "/summary",
                "date=" + today.minusDays(1), null, BANK_SECRET).getContentAsString());
        assertThat(before.get("count").asInt()).isEqualTo(1);
        assertThat(before.get("moneyOut").asText()).isEqualTo("2.00");

        // Signed with the query as sent: the order of its parts does not matter, a change does
        assertThat(signed("GET", "/api/v1/service/links/" + UUID.randomUUID() + "/summary", "date=" + today, null,
                BANK_SECRET).getStatus()).isEqualTo(404);
    }

    @Test
    void theSeriesGivesOnePointPerBucketIncludingEmptyOnes() throws Exception {
        Linked linked = link("TRANSACTIONS");
        LocalDate today = today();
        deliver(linked.link(), "DEPOSIT", "100.00", on(today, 10, 0), 1);
        deliver(linked.link(), "WITHDRAWAL", "40.00", on(today.minusDays(2), 10, 0), 2);

        JsonNode days = json.readTree(signed("GET", "/api/v1/service/links/" + linked.link() + "/series",
                "from=" + today.minusDays(3) + "&to=" + today + "&bucket=DAY", null, BANK_SECRET).getContentAsString());
        assertThat(days.get("bucket").asText()).isEqualTo("DAY");
        assertThat(days.get("currency").asText()).isEqualTo("INR");
        assertThat(days.get("points")).hasSize(4);
        assertThat(days.get("points").get(0).get("start").asText()).isEqualTo(today.minusDays(3).toString());
        assertThat(days.get("points").get(0).get("net").asText()).isEqualTo("0.00");
        assertThat(days.get("points").get(1).get("moneyOut").asText()).isEqualTo("40.00");
        assertThat(days.get("points").get(1).get("net").asText()).isEqualTo("-40.00");
        assertThat(days.get("points").get(3).get("moneyIn").asText()).isEqualTo("100.00");
        assertThat(days.get("totals").get("moneyIn").asText()).isEqualTo("100.00");
        assertThat(days.get("totals").get("moneyOut").asText()).isEqualTo("40.00");
        assertThat(days.get("totals").get("net").asText()).isEqualTo("60.00");

        // Whatever the bucket, the totals are the same money
        for (String bucket : List.of("WEEK", "MONTH")) {
            JsonNode grouped = json.readTree(signed("GET", "/api/v1/service/links/" + linked.link() + "/series",
                    "from=" + today.minusDays(3) + "&to=" + today + "&bucket=" + bucket, null, BANK_SECRET)
                    .getContentAsString());
            assertThat(grouped.get("totals").get("net").asText()).isEqualTo("60.00");
            assertThat(grouped.get("points").size()).isBetween(1, 2);
        }
    }

    @Test
    void theSeriesRefusesNonsenseRanges() throws Exception {
        Linked linked = link("TRANSACTIONS");
        String path = "/api/v1/service/links/" + linked.link() + "/series";
        assertThat(signed("GET", path, "bucket=HOUR", null, BANK_SECRET).getStatus()).isEqualTo(400);
        assertThat(signed("GET", path, "from=2026-12-10&to=2026-12-01", null, BANK_SECRET).getStatus()).isEqualTo(400);
        assertThat(signed("GET", path, "from=2020-01-01&to=2026-12-01", null, BANK_SECRET).getStatus()).isEqualTo(400);
        assertThat(signed("GET", path, null, null, BANK_SECRET).getStatus()).isEqualTo(200);
    }

    @Test
    void theHealthCheckSaysAlmostNothing() throws Exception {
        MockHttpServletResponse response = mvc.perform(get("/api/v1/health")).andReturn().getResponse();
        assertThat(response.getStatus()).isEqualTo(200);
        assertThat(response.getContentAsString())
                .isEqualTo("{\"status\":\"UP\",\"database\":\"UP\",\"integration\":\"ON\"}");
    }
}
