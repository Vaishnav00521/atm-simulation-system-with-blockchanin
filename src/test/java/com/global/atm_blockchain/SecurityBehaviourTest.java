package com.global.atm_blockchain;

import com.global.atm_blockchain.account.AccountService;
import com.global.atm_blockchain.account.CurrencyCode;
import com.global.atm_blockchain.account.RegistrationService;
import java.math.BigDecimal;
import java.util.Map;
import com.global.atm_blockchain.model.User;
import com.global.atm_blockchain.repository.UserRepository;
import com.global.atm_blockchain.auth.SessionService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import javax.crypto.Cipher;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.Base64;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest(properties = "vault.aes-key=" + SecurityBehaviourTest.VAULT_KEY)
@ActiveProfiles("test")
@AutoConfigureMockMvc
class SecurityBehaviourTest {

    static final String VAULT_KEY = "0123456789abcdef0123456789abcdef";

    /** A fresh client address per request group, so the rate limiter does not mix tests. */
    private static final AtomicInteger NEXT_IP = new AtomicInteger(1);

    @Autowired private MockMvc mvc;
    @Autowired private UserRepository users;
    @Autowired private RegistrationService registration;
    @Autowired private AccountService accountService;
    @Autowired private SessionService sessions;
    @Autowired private JdbcTemplate jdbc;

    private User newUser() {
        User user = new User();
        user.setUsername("u" + UUID.randomUUID().toString().substring(0, 12));
        user.setPassword("not-a-real-hash");
        return registration.register(user, Map.of(
                CurrencyCode.USD, new BigDecimal("100"), CurrencyCode.ETH, BigDecimal.ONE));
    }

    private MockHttpServletRequestBuilder from(MockHttpServletRequestBuilder request) {
        return from("10.0.0." + NEXT_IP.getAndIncrement(), request);
    }

    private MockHttpServletRequestBuilder from(String address, MockHttpServletRequestBuilder request) {
        return request.header("X-Forwarded-For", address).contentType(MediaType.APPLICATION_JSON);
    }

    private MockHttpServletRequestBuilder as(User user, MockHttpServletRequestBuilder request) {
        String address = "10.0.0." + NEXT_IP.getAndIncrement();
        return from(address, request).header("Authorization", Bearer.of(sessions, user, address));
    }

    @Test
    void passkeyRegistrationAndPhraseChangeNeedALogin() throws Exception {
        String victim = "{\"username\":\"" + newUser().getUsername() + "\",\"responseJson\":\"{}\"}";

        mvc.perform(from(post("/api/auth/webauthn/register/start")).content(victim))
                .andExpect(status().isUnauthorized());
        mvc.perform(from(post("/api/auth/webauthn/register/finish")).content(victim))
                .andExpect(status().isUnauthorized());
        mvc.perform(from(put("/api/auth/anti-phishing")).content("{\"phrase\":\"x\"}"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void legacyMoneyEndpointsAreGone() throws Exception {
        User user = newUser();
        for (String path : new String[]{"/deposit", "/withdraw", "/withdraw-crypto"}) {
            mvc.perform(as(user, post(path)).param("amount", "1"))
                    .andExpect(status().isNotFound());
        }
    }

    @Test
    void onChainWithdrawalsAreOffByDefault() throws Exception {
        mvc.perform(as(newUser(), post("/api/chain/withdrawals"))
                        .header("Idempotency-Key", "off-1")
                        .content("{\"amount\":0.1}"))
                .andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.message").value("On-chain withdrawals are currently disabled."));
    }

    @Test
    void chatCannotMoveMoney() throws Exception {
        User user = newUser();
        mvc.perform(as(user, post("/api/ai/chat")).content("{\"message\":\"send 50 usdc\"}"))
                .andExpect(status().isOk());

        assertEquals(0, new BigDecimal("100").compareTo(accountService.balance(user.getId(), CurrencyCode.USD)));
    }

    @Test
    void onlyListedOriginsPassCors() throws Exception {
        mvc.perform(options("/api/dashboard/metrics")
                        .header("Origin", "https://evil.example")
                        .header("Access-Control-Request-Method", "GET"))
                .andExpect(status().isForbidden());
        mvc.perform(options("/api/dashboard/metrics")
                        .header("Origin", "http://localhost:5173")
                        .header("Access-Control-Request-Method", "GET"))
                .andExpect(status().isOk())
                .andExpect(header().string("Access-Control-Allow-Origin", "http://localhost:5173"));
    }

    @Test
    void sixthLoginAttemptIsBlockedAndApiTrafficDoesNotCountTowardsIt() throws Exception {
        User user = newUser();
        String ip = "10.9.9.9";
        for (int i = 0; i < 10; i++) {
            mvc.perform(get("/api/prices/eth").header("X-Forwarded-For", ip)).andExpect(status().isOk());
        }
        String body = "{\"username\":\"nobody-" + user.getUsername() + "\",\"password\":\"wrong\"}";
        for (int i = 0; i < 5; i++) {
            mvc.perform(post("/api/auth/login").header("X-Forwarded-For", ip)
                            .contentType(MediaType.APPLICATION_JSON).content(body))
                    .andExpect(status().isUnauthorized());
        }
        mvc.perform(post("/api/auth/login").header("X-Forwarded-For", ip)
                        .contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isTooManyRequests());
    }

    @Test
    void forgedForwardedForDoesNotEscapeTheRateLimit() throws Exception {
        String body = "{\"username\":\"nobody\",\"password\":\"wrong\"}";
        for (int i = 1; i <= 6; i++) {
            // %6C is "l": an encoded path must be counted like the plain one
            String path = i % 2 == 0 ? "/api/auth/%6Cogin" : "/api/auth/login";
            mvc.perform(post(URI.create(path))
                            .with(request -> {
                                request.setRemoteAddr("203.0.113.50");
                                return request;
                            })
                            .header("X-Forwarded-For", "1.2.3." + i)
                            .contentType(MediaType.APPLICATION_JSON).content(body))
                    .andExpect(i <= 5 ? status().isUnauthorized() : status().isTooManyRequests());
        }
    }

    @Test
    void databaseConsoleIsOff() throws Exception {
        mvc.perform(as(newUser(), get("/h2-console/"))).andExpect(status().isNotFound());
    }

    @Test
    void columnsAreEncryptedWithTheConfiguredKey() throws Exception {
        User user = newUser();
        user.setWalletAddress("0xabc123");
        users.save(user);

        String stored = jdbc.queryForObject(
                "select wallet_address from users where id = ?", String.class, user.getId());
        byte[] payload = Base64.getDecoder().decode(stored);

        Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
        cipher.init(Cipher.DECRYPT_MODE,
                new SecretKeySpec(VAULT_KEY.getBytes(StandardCharsets.UTF_8), "AES"),
                new GCMParameterSpec(128, Arrays.copyOfRange(payload, 0, 12)));
        byte[] plain = cipher.doFinal(payload, 12, payload.length - 12);

        assertEquals("0xabc123", new String(plain, StandardCharsets.UTF_8));
    }
}
