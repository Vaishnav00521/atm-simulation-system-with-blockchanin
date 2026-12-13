package com.global.atm_blockchain;

import com.fasterxml.jackson.databind.JsonNode;
import com.global.atm_blockchain.account.CurrencyCode;
import com.global.atm_blockchain.chain.ChainOutbox;
import com.global.atm_blockchain.model.User;
import com.global.atm_blockchain.repository.UserRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.web3j.crypto.ECKeyPair;
import org.web3j.crypto.Keys;
import org.web3j.crypto.Sign;
import org.web3j.utils.Numeric;

import java.math.BigInteger;
import java.nio.charset.StandardCharsets;
import java.time.LocalDateTime;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

/** Linking a wallet, and on-chain withdrawals through the outbox against a fake chain. */
@SpringBootTest(properties = {
        "app.chain.enabled=true",
        "app.chain.chain-id=31337",
        "app.chain.contract-address=0x1111111111111111111111111111111111111111",
        "app.chain.explorer-url=https://explorer.example/"
})
@Import(ChainWithdrawalTest.Chain.class)
class ChainWithdrawalTest extends ApiTestSupport {

    private static final String PASSWORD = "correct horse battery";
    private static final String WALLET = "0x2222222222222222222222222222222222222222";

    @TestConfiguration
    static class Chain {
        @Bean
        @Primary
        FakeChain fakeChain() {
            return new FakeChain();
        }
    }

    @DynamicPropertySource
    static void operatorKey(DynamicPropertyRegistry registry) throws Exception {
        String key = Numeric.toHexStringNoPrefixZeroPadded(Keys.createEcKeyPair().getPrivateKey(), 64);
        registry.add("app.chain.private-key", () -> key);
    }

    @Autowired private FakeChain chain;
    @Autowired private ChainOutbox outbox;
    @Autowired private UserRepository users;
    @Autowired private org.springframework.security.crypto.password.PasswordEncoder passwords;

    @BeforeEach
    void cleanChain() {
        jdbc.update("delete from chain_transfers");
        chain.reset(31337);
    }

    // ---- Linking a wallet ----

    @Test
    void aWalletIsLinkedOnlyWithItsSignatureAndThePassword() throws Exception {
        User user = userWithPassword();
        ECKeyPair key = Keys.createEcKeyPair();
        String address = Keys.toChecksumAddress("0x" + Keys.getAddress(key));

        JsonNode challenge = body(send(user, post("/api/wallet/challenge")));
        String message = challenge.get("message").asText();
        assertTrue(message.contains(user.getUsername()), message);
        String signature = sign(message, key);

        assertEquals(403, link(user, challenge, address, signature, "wrong password").getStatus());
        MockHttpServletResponse linked = link(user, challenge, address, signature, PASSWORD);
        assertEquals(200, linked.getStatus(), linked.getContentAsString());
        assertEquals(address, body(send(user, get("/api/wallet"))).get("address").asText());

        assertEquals(400, link(user, challenge, address, signature, PASSWORD).getStatus(), "one use only");

        MockHttpServletResponse unlinked = send(user, post("/api/wallet/unlink")
                .content("{\"password\":\"" + PASSWORD + "\"}"));
        assertEquals(200, unlinked.getStatus(), unlinked.getContentAsString());
        assertTrue(body(send(user, get("/api/wallet"))).get("address").isNull());
    }

    @Test
    void someoneElsesAddressOrChallengeIsRefused() throws Exception {
        User user = userWithPassword();
        User other = userWithPassword();
        ECKeyPair key = Keys.createEcKeyPair();
        String address = "0x" + Keys.getAddress(key);

        JsonNode challenge = body(send(user, post("/api/wallet/challenge")));
        String signature = sign(challenge.get("message").asText(), key);
        assertEquals(400, link(user, challenge, WALLET, signature, PASSWORD).getStatus(), "not the signer");
        JsonNode second = body(send(user, post("/api/wallet/challenge")));
        assertEquals(400, link(other, second, address, sign(second.get("message").asText(), key), PASSWORD)
                .getStatus(), "another account's challenge");
        JsonNode third = body(send(user, post("/api/wallet/challenge")));
        assertEquals(400, link(user, third, address, "0x1234", PASSWORD).getStatus(), "not a signature");

        assertNull(users.findById(user.getId()).orElseThrow().getWalletAddress());
    }

    @Test
    void theFrontendConfigurationHoldsNothingSecret() throws Exception {
        String config = mvc.perform(get("/api/config")).andReturn().getResponse().getContentAsString();
        JsonNode node = json.readTree(config);
        assertTrue(node.at("/chain/enabled").asBoolean());
        assertEquals(31337, node.at("/chain/chainId").asInt());
        assertFalse(config.toLowerCase().contains("key"), config);
    }

    // ---- Withdrawals ----

    @Test
    void aWithdrawalIsDebitedAtOnceAndConfirmedWhenMined() throws Exception {
        User user = userWithWallet("2");

        MockHttpServletResponse accepted = withdraw(user, "0.25", "w1");
        assertEquals(200, accepted.getStatus(), accepted.getContentAsString());
        assertEquals("PENDING", body(accepted).get("status").asText());
        assertBalance("1.75", user, CurrencyCode.ETH);

        outbox.run();
        assertEquals("SUBMITTED", status(user));
        assertTrue(chain.payouts.isEmpty(), "nothing is mined yet");

        chain.mine();
        outbox.run();

        assertEquals("CONFIRMED", status(user));
        assertEquals("SUCCESS", transactionStatus(body(accepted)));
        assertEquals(new BigInteger("250000000000000000"), chain.totalPaidWei());
        assertEquals(WALLET, chain.payouts.get(0).to());
        JsonNode listed = body(send(user, get("/api/chain/withdrawals"))).get(0);
        assertEquals("https://explorer.example/tx/" + listed.get("txHash").asText(),
                listed.get("explorerUrl").asText());
        assertLedgerMatchesBalances();
    }

    @Test
    void theSameKeyDebitsAndPaysOnce() throws Exception {
        User user = userWithWallet("2");

        withdraw(user, "0.1", "same");
        MockHttpServletResponse again = withdraw(user, "0.1", "same");

        assertEquals("true", again.getHeader("Idempotent-Replayed"));
        assertBalance("1.9", user, CurrencyCode.ETH);
        settleEverything();
        assertEquals(1, chain.payouts.size());
    }

    @Test
    void withdrawalsAreRefusedWithoutAWalletAboveTheLimitOrAboveTheBalance() throws Exception {
        assertEquals(409, withdraw(newUser("0", "1"), "0.1", "a").getStatus());
        User user = userWithWallet("0.2");
        assertEquals(422, withdraw(user, "0.6", "b").getStatus(), "over app.chain.max-withdrawal");
        assertEquals(422, withdraw(user, "0.3", "c").getStatus(), "more than the balance");
        assertEquals(400, send(user, post("/api/chain/withdrawals").content("{\"amount\":0.1}")).getStatus(),
                "no Idempotency-Key");
        assertBalance("0.2", user, CurrencyCode.ETH);
        assertEquals(0, jdbc.queryForObject("select count(*) from chain_transfers", Integer.class));
    }

    @Test
    void eachPaymentGetsItsOwnNonce() throws Exception {
        User first = userWithWallet("1");
        User second = userWithWallet("1");
        withdraw(first, "0.1", "n1");
        withdraw(second, "0.2", "n2");

        outbox.run();

        assertEquals(java.util.List.of(0L, 1L), jdbc.queryForList(
                "select nonce from chain_transfers order by nonce", Long.class));
        settleEverything();
        assertEquals(2, chain.payouts.size());
    }

    @Test
    void aRefusedPaymentIsReturnedToTheBalance() throws Exception {
        User user = userWithWallet("1");
        JsonNode accepted = body(withdraw(user, "0.4", "r1"));
        chain.refuse = true;

        outbox.run();

        assertEquals("FAILED", status(user));
        assertEquals("FAILED", transactionStatus(accepted));
        assertBalance("1", user, CurrencyCode.ETH);
        assertEquals("REVERSAL", history(user, "").at("/items/0/type").asText());
        assertLedgerMatchesBalances();

        outbox.run();
        assertBalance("1", user, CurrencyCode.ETH);
    }

    @Test
    void aRevertedTransactionIsReturnedToTheBalance() throws Exception {
        User user = userWithWallet("1");
        withdraw(user, "0.4", "r2");
        outbox.run();
        chain.revertWhenMined = true;

        chain.mine();
        outbox.run();

        assertEquals("FAILED", status(user));
        assertBalance("1", user, CurrencyCode.ETH);
        assertLedgerMatchesBalances();
    }

    @Test
    void aRevertIsNotReturnedIfTheContractHasAlreadyPaid() throws Exception {
        User user = userWithWallet("1");
        withdraw(user, "0.4", "r3");
        outbox.run();
        chain.markPaid(jdbc.queryForObject("select reference from chain_transfers", String.class));

        chain.mine();
        outbox.run();

        assertEquals("CONFIRMED", status(user));
        assertBalance("0.6", user, CurrencyCode.ETH);
    }

    @Test
    void anUnreachableNodeDelaysThePaymentAndNothingElse() throws Exception {
        User user = userWithWallet("1");
        withdraw(user, "0.1", "d1");
        chain.down = true;

        outbox.run();

        assertEquals("PENDING", status(user));
        assertBalance("0.9", user, CurrencyCode.ETH);
        assertEquals(1, jdbc.queryForObject("select attempts from chain_transfers", Integer.class));

        chain.down = false;
        makeDue();
        settleEverything();
        assertEquals("CONFIRMED", status(user));
        assertEquals(1, chain.payouts.size());
    }

    @Test
    void aLostAnswerToABroadcastDoesNotPayTwice() throws Exception {
        User user = userWithWallet("1");
        withdraw(user, "0.1", "d2");
        chain.loseNextResponse = true;

        outbox.run();
        assertEquals("SIGNED", status(user), "saved before it was sent");
        String firstHash = jdbc.queryForObject("select tx_hash from chain_transfers", String.class);
        chain.mine();
        makeDue();
        outbox.run();

        assertEquals("CONFIRMED", status(user));
        assertEquals(firstHash, jdbc.queryForObject("select tx_hash from chain_transfers", String.class));
        assertEquals(1, chain.payouts.size());
    }

    @Test
    void aNonceTakenByAnotherTransactionIsReplacedByANewOne() throws Exception {
        User user = userWithWallet("1");
        withdraw(user, "0.1", "d3");
        outbox.run();
        chain.useNextNonceElsewhere();

        outbox.run();
        assertEquals("PENDING", status(user));
        settleEverything();

        assertEquals("CONFIRMED", status(user));
        assertEquals(1, jdbc.queryForObject("select nonce from chain_transfers", Long.class));
        assertEquals(1, chain.payouts.size());
    }

    @Test
    void aStuckPaymentIsOfferedHigherFeesAndEitherVersionCounts() throws Exception {
        User user = userWithWallet("1");
        withdraw(user, "0.1", "d4");
        outbox.run();
        String original = chain.sent.get(0);
        jdbc.update("update chain_transfers set submitted_at = ?", LocalDateTime.now().minusHours(1));

        outbox.run();

        assertEquals(2, chain.sent.size());
        assertNotEquals(original, chain.sent.get(1));
        assertEquals(1, jdbc.queryForObject(
                "select count(*) from chain_transfers where max_priority_fee > 1000000000 "
                        + "and max_fee_per_gas > 3000000000 and nonce = 0", Integer.class));

        chain.mine(original);
        outbox.run();
        assertEquals("CONFIRMED", status(user));
        assertEquals(original, jdbc.queryForObject("select tx_hash from chain_transfers", String.class));
        assertEquals(1, chain.payouts.size());
    }

    @Test
    void aTransactionTheNodeForgotIsSentAgain() throws Exception {
        User user = userWithWallet("1");
        withdraw(user, "0.1", "d5");
        outbox.run();
        chain.forgetMempool();
        jdbc.update("update chain_transfers set broadcast_at = ?", LocalDateTime.now().minusMinutes(5));

        outbox.run();
        chain.mine();
        outbox.run();

        assertEquals("CONFIRMED", status(user));
        assertEquals(chain.sent.get(0), chain.sent.get(1));
    }

    @Test
    void nothingIsSentToANodeOnAnotherNetwork() throws Exception {
        User user = userWithWallet("1");
        withdraw(user, "0.1", "d6");
        chain.id = 5;

        outbox.run();

        assertEquals("PENDING", status(user));
        assertTrue(chain.sent.isEmpty());
    }

    // ---- Helpers ----

    private User userWithPassword() {
        User user = newUser("u" + UUID.randomUUID().toString().substring(0, 12), "0", "1");
        user.setPassword(passwords.encode(PASSWORD));
        return users.save(user);
    }

    private User userWithWallet(String eth) {
        User user = newUser("0", eth);
        user.setWalletAddress(WALLET);
        return users.save(user);
    }

    private static String sign(String message, ECKeyPair key) {
        Sign.SignatureData data = Sign.signPrefixedMessage(message.getBytes(StandardCharsets.UTF_8), key);
        return Numeric.toHexString(data.getR()) + Numeric.toHexStringNoPrefix(data.getS())
                + Numeric.toHexStringNoPrefix(data.getV());
    }

    private MockHttpServletResponse link(User user, JsonNode challenge, String address, String signature,
                                         String password) throws Exception {
        return send(user, post("/api/wallet/link").content(json.writeValueAsString(java.util.Map.of(
                "challengeId", challenge.get("challengeId").asText(),
                "address", address, "signature", signature, "password", password))));
    }

    private MockHttpServletResponse withdraw(User user, String amount, String key) throws Exception {
        return send(user, post("/api/chain/withdrawals").header("Idempotency-Key", key)
                .content("{\"amount\":" + amount + "}"));
    }

    private String status(User user) {
        return jdbc.queryForObject("select status from chain_transfers where user_id = ?", String.class, user.getId());
    }

    private String transactionStatus(JsonNode view) {
        return jdbc.queryForObject("select status from transactions where reference_id = ?", String.class,
                view.get("reference").asText());
    }

    private void makeDue() {
        jdbc.update("update chain_transfers set next_attempt_at = ?", LocalDateTime.now().minusMinutes(1));
    }

    private void settleEverything() {
        outbox.run();
        chain.mine();
        outbox.run();
    }
}
