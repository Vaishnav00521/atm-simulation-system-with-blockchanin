package com.global.atm_blockchain.fraud;

import com.fasterxml.jackson.databind.JsonNode;
import com.global.atm_blockchain.account.User;
import com.global.atm_blockchain.common.ApiException;
import com.global.atm_blockchain.payment.PaymentType;
import com.global.atm_blockchain.support.ApiTestSupport;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DataAccessException;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

/** Alerts for large payments and repeated refusals, and who may see them. */
class FraudAlertTest extends ApiTestSupport {

    private JsonNode alerts(User user) throws Exception {
        return body(send(user, get("/api/alerts"))).get("alerts");
    }

    private int count(User user, String kind) throws Exception {
        int found = 0;
        for (JsonNode alert : alerts(user)) {
            if (alert.get("kind").asText().equals(kind)) {
                found++;
            }
        }
        return found;
    }

    @Test
    void aLargeWithdrawalRaisesOneAlertAndASmallerOneNone() throws Exception {
        User user = newUser("100000");
        assertEquals(200, payment(user, "withdraw", newKey(), money("24999.99")).getStatus());
        assertEquals(0, alerts(user).size());

        String key = newKey();
        JsonNode paid = body(payment(user, "withdraw", key, money("25000")));
        // The same request sent again is the same payment, so it is not flagged again
        payment(user, "withdraw", key, money("25000"));

        assertEquals(1, alerts(user).size());
        JsonNode alert = alerts(user).get(0);
        assertEquals("LARGE_AMOUNT", alert.get("kind").asText());
        assertEquals("WITHDRAW of INR 25000.00", alert.get("detail").asText());
        assertEquals(paid.get("reference").asText(), alert.get("reference").asText());
    }

    @Test
    void aLargeTransferIsFlaggedForTheSenderOnly() throws Exception {
        User sender = newUser("100000");
        User recipient = newUser("0");
        assertEquals(200, payment(sender, "transfer", newKey(), transferTo(recipient, "30000")).getStatus());

        assertEquals(1, count(sender, "LARGE_AMOUNT"));
        assertEquals(0, alerts(recipient).size());
    }

    @Test
    void depositsAndRefusedPaymentsAreNotFlaggedAsLarge() throws Exception {
        User user = newUser("10");
        assertEquals(200, payment(user, "deposit", newKey(), money("40000")).getStatus());
        assertEquals(422, payment(user, "withdraw", newKey(), money("45000")).getStatus());

        assertEquals(0, alerts(user).size());
    }

    @Test
    void fiveRefusalsRaiseOneAlert() throws Exception {
        User user = newUser("1");
        for (int i = 0; i < 4; i++) {
            assertThrows(ApiException.class, () -> pay(user, PaymentType.WITHDRAW, "50", null, newKey()));
        }
        assertEquals(0, alerts(user).size());

        for (int i = 0; i < 3; i++) {
            assertThrows(ApiException.class, () -> pay(user, PaymentType.WITHDRAW, "50", null, newKey()));
        }
        assertEquals(1, count(user, "REPEATED_FAILURES"));
        assertEquals("5 refused attempts in 15 minutes", alerts(user).get(0).get("detail").asText());
    }

    @Test
    void refusedPaymentsAreListedAsFailedForTheirOwnerOnly() throws Exception {
        User user = newUser("10");
        User other = newUser("0");
        assertEquals(422, payment(user, "withdraw", newKey(), money("45")).getStatus());
        assertEquals(200, payment(user, "withdraw", newKey(), money("1")).getStatus());

        JsonNode failed = body(send(user, get("/api/transactions/failed")));

        assertEquals(1, failed.get("totalElements").asInt(), failed.toString());
        JsonNode first = failed.get("items").get(0);
        assertEquals("WITHDRAW", first.get("type").asText());
        assertEquals("FAILED", first.get("status").asText());
        assertEquals("45 INR", first.get("request").asText());
        assertEquals("Insufficient INR balance.", first.get("reason").asText());
        assertFalse(first.get("timestamp").asText().isBlank());
        assertEquals(0, body(send(other, get("/api/transactions/failed"))).get("totalElements").asInt());
    }

    @Test
    void anAlertIsSeenAndMarkedOnlyByItsOwner() throws Exception {
        User user = newUser("100000");
        User other = newUser("0");
        payment(user, "withdraw", newKey(), money("26000"));
        long id = alerts(user).get(0).get("id").asLong();

        assertEquals(0, alerts(other).size());
        assertEquals(404, send(other, post("/api/alerts/" + id + "/acknowledge")).getStatus());
        assertEquals(1, body(send(user, get("/api/alerts"))).get("unacknowledged").asInt());

        assertEquals(200, send(user, post("/api/alerts/" + id + "/acknowledge")).getStatus());
        JsonNode after = body(send(user, get("/api/alerts")));
        assertEquals(0, after.get("unacknowledged").asInt());
        assertFalse(after.get("alerts").get(0).get("acknowledgedAt").isNull());
    }

    @Test
    void theAdministratorSeesEveryonesAlertsAndNobodyElseDoes() throws Exception {
        User user = newUser("100000");
        User admin = newUser("0");
        payment(user, "withdraw", newKey(), money("27000"));

        assertEquals(403, send(admin, get("/api/admin/alerts")).getStatus());
        jdbc.update("update users set role = 'ADMIN' where id = ?", admin.getId());

        JsonNode all = body(send(admin, get("/api/admin/alerts?size=100")));
        assertTrue(all.findValuesAsText("username").contains(user.getUsername()), all.toString());
    }

    @Test
    void theApplicationCannotRewriteOrRemoveAnAlert() throws Exception {
        User user = newUser("100000");
        payment(user, "withdraw", newKey(), money("28000"));

        assertThrows(DataAccessException.class, () -> jdbc.update("update fraud_alerts set detail = 'nothing'"));
        assertThrows(DataAccessException.class, () -> jdbc.update("delete from fraud_alerts"));
    }
}
