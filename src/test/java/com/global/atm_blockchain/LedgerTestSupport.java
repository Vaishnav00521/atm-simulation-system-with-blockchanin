package com.global.atm_blockchain;

import com.global.atm_blockchain.account.AccountService;
import com.global.atm_blockchain.account.CurrencyCode;
import com.global.atm_blockchain.account.RegistrationService;
import com.global.atm_blockchain.model.User;
import com.global.atm_blockchain.payment.PaymentCommand;
import com.global.atm_blockchain.payment.PaymentResult;
import com.global.atm_blockchain.payment.PaymentService;
import com.global.atm_blockchain.payment.PaymentType;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;

import java.math.BigDecimal;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;

/** Helpers for tests that move money. */
abstract class LedgerTestSupport {

    @Autowired protected RegistrationService registration;
    @Autowired protected PaymentService payments;
    @Autowired protected AccountService accountService;
    @Autowired protected JdbcTemplate jdbc;

    protected User newUser(String usd, String eth) {
        return newUser("u" + UUID.randomUUID().toString().substring(0, 12), usd, eth);
    }

    protected User newUser(String username, String usd, String eth) {
        User user = new User();
        user.setUsername(username);
        user.setPassword("not-a-real-hash");
        return registration.register(user, Map.of(
                CurrencyCode.USD, new BigDecimal(usd), CurrencyCode.ETH, new BigDecimal(eth)));
    }

    protected PaymentResult pay(User user, PaymentType type, CurrencyCode currency, String amount,
                                String recipient, String key) {
        return payments.execute(new PaymentCommand(user.getUsername(), type, currency, new BigDecimal(amount),
                recipient, key, "test"));
    }

    protected static String newKey() {
        return UUID.randomUUID().toString();
    }

    protected void assertBalance(String expected, User user, CurrencyCode currency) {
        BigDecimal actual = accountService.balance(user.getId(), currency);
        assertEquals(0, new BigDecimal(expected).compareTo(actual), currency + " balance was " + actual);
    }

    /** Every balance must be exactly the sum of its ledger entries, for every account. */
    protected void assertLedgerMatchesBalances() {
        assertEquals(0, jdbc.queryForObject("""
                select count(*) from accounts a
                where a.balance <> (select coalesce(sum(l.amount), 0) from ledger_entries l
                                    where l.account_id = a.id)
                """, Integer.class));
    }
}
