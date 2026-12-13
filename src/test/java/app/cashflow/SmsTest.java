package app.cashflow;

import app.cashflow.auth.Cleanup;
import app.cashflow.common.Db;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.regex.Pattern;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

/** Sign-in codes going out through a stand-in for the SMS provider. */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class SmsTest {

    private static final List<String> SENT = new CopyOnWriteArrayList<>();
    private static volatile String answer = "{\"type\":\"success\"}";
    private static final HttpServer PROVIDER = start();

    @Autowired MockMvc mvc;
    @Autowired Db db;
    @Autowired Cleanup cleanup;

    private static HttpServer start() {
        try {
            HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
            server.createContext("/send", exchange -> {
                SENT.add(exchange.getRequestHeaders().getFirst("authkey") + " "
                        + new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
                byte[] body = answer.getBytes(StandardCharsets.UTF_8);
                exchange.sendResponseHeaders(200, body.length);
                exchange.getResponseBody().write(body);
                exchange.close();
            });
            server.start();
            return server;
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
    }

    @AfterAll
    static void stop() {
        PROVIDER.stop(0);
    }

    @DynamicPropertySource
    static void settings(DynamicPropertyRegistry registry) {
        registry.add("app.otp.expose", () -> "false");
        registry.add("app.otp.daily-limit", () -> "3");
        registry.add("app.sms.url", () -> "http://127.0.0.1:" + PROVIDER.getAddress().getPort() + "/send");
        registry.add("app.sms.key-header", () -> "authkey");
        registry.add("app.sms.key", () -> "test-key");
        registry.add("app.sms.body", () -> "{\"mobiles\":\"{mobile}\",\"otp\":\"{code}\"}");
        registry.add("app.sms.success", () -> "\"type\":\"success\"");
    }

    private MvcResult ask(String phone) throws Exception {
        return mvc.perform(post("/api/auth/code").contentType(MediaType.APPLICATION_JSON)
                .content("{\"phone\":\"" + phone + "\"}")).andReturn();
    }

    @Test
    void theCodeGoesByTextAndNeverToTheBrowser() throws Exception {
        db.sql("delete from otp_codes").update();
        answer = "{\"type\":\"success\"}";
        SENT.clear();

        MvcResult sent = ask("9812345678");
        assertThat(sent.getResponse().getStatus()).isEqualTo(200);
        assertThat(sent.getResponse().getContentAsString()).doesNotContain("devCode");
        var code = Pattern.compile("\"otp\":\"(\\d{6})\"").matcher(SENT.get(0));
        assertThat(code.find()).as(SENT.get(0)).isTrue();
        assertThat(SENT.get(0)).startsWith("test-key ").contains("\"mobiles\":\"919812345678\"");
        assertThat(mvc.perform(post("/api/auth/verify").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"phone\":\"9812345678\",\"code\":\"" + code.group(1) + "\"}"))
                .andReturn().getResponse().getStatus()).isEqualTo(200);

        // A failure the provider reports inside a 200 answer is still a failure
        answer = "{\"type\":\"error\",\"message\":\"template not approved\"}";
        assertThat(ask("9812345679").getResponse().getStatus()).isEqualTo(502);

        answer = "{\"type\":\"success\"}";
        assertThat(ask("9812345680").getResponse().getStatus()).isEqualTo(200);
        assertThat(ask("9812345681").getResponse().getStatus()).as("past the daily limit").isEqualTo(429);
        assertThat(SENT).hasSize(3);

        // Old codes, which hold phone and network addresses, are deleted
        db.sql("update otp_codes set created_at = ?").params(db.now().minusDays(3)).update();
        cleanup.run();
        assertThat(db.sql("select count(*) from otp_codes").query(Integer.class).single()).isZero();
    }
}
