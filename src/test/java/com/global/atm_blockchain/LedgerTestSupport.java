package com.global.atm_blockchain;

import com.global.atm_blockchain.account.AccountService;
import com.global.atm_blockchain.account.RegistrationService;
import com.global.atm_blockchain.model.User;
import com.global.atm_blockchain.payment.PaymentCommand;
import com.global.atm_blockchain.payment.PaymentResult;
import com.global.atm_blockchain.payment.PaymentService;
import com.global.atm_blockchain.payment.PaymentType;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.env.Environment;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;

import java.math.BigDecimal;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;

/** Helpers for tests that move money. */
abstract class LedgerTestSupport {

    @Autowired protected RegistrationService registration;
    @Autowired protected PaymentService payments;
    @Autowired protected AccountService accountService;
    @Autowired protected JdbcTemplate jdbc;
    @Autowired protected Environment environment;

    protected User newUser(String balance) {
        return newNamedUser("u" + UUID.randomUUID().toString().substring(0, 12), balance);
    }

    protected User newNamedUser(String username, String balance) {
        User user = new User();
        user.setUsername(username);
        user.setPassword("not-a-real-hash");
        return registration.register(user, new BigDecimal(balance));
    }

    /** Moves money without the approval step, which ApprovalTest covers: these test the ledger. */
    protected PaymentResult pay(User user, PaymentType type, String amount, String recipient, String key) {
        return payments.execute(new PaymentCommand(user.getUsername(), type, new BigDecimal(amount),
                recipient, key, "test", null, true));
    }

    protected static String newKey() {
        return UUID.randomUUID().toString();
    }

    protected void assertBalance(String expected, User user) {
        BigDecimal actual = accountService.balance(user.getId());
        assertEquals(0, new BigDecimal(expected).compareTo(actual), "balance was " + actual);
    }

    /** Every balance is the sum of its ledger entries, and every movement has two sides that cancel. */
    protected void assertLedgerMatchesBalances() {
        assertEquals(0, jdbc.queryForObject("""
                select count(*) from accounts a
                where a.user_id is not null
                  and a.balance <> (select coalesce(sum(l.amount), 0) from ledger_entries l
                                    where l.account_id = a.id)
                """, Integer.class));
        assertEquals(0, jdbc.queryForObject("""
                select count(*) from (select transaction_id from ledger_entries
                                      group by transaction_id having sum(amount) <> 0 or count(*) <> 2) unbalanced
                """, Integer.class));
    }

    /**
     * The database as its owner, who can switch the protections off. For setting up what the
     * application itself cannot do, such as making a transaction look a week old.
     */
    protected JdbcTemplate asOwner() {
        return new JdbcTemplate(new DriverManagerDataSource(environment.getProperty("spring.datasource.url"),
                TestDatabase.OWNER, TestDatabase.PASSWORD));
    }

    /** Changes history behind the application's back, with the append-only trigger off. */
    protected void tamper(String table, String sql, Object... arguments) {
        JdbcTemplate owner = asOwner();
        owner.execute("alter table " + table + " disable trigger " + table + "_append_only");
        try {
            owner.update(sql, arguments);
        } finally {
            owner.execute("alter table " + table + " enable trigger " + table + "_append_only");
        }
    }
}
