package com.global.atm_blockchain;

import com.global.atm_blockchain.ledger.Checkpoint;
import com.global.atm_blockchain.ledger.CheckpointStore;
import com.global.atm_blockchain.ledger.LedgerJobs;
import com.global.atm_blockchain.ledger.LedgerRow;
import com.global.atm_blockchain.ledger.LedgerVerifier;
import com.global.atm_blockchain.model.User;
import com.global.atm_blockchain.payment.PaymentType;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataAccessException;
import org.springframework.test.annotation.DirtiesContext;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/** The ledger cannot be rewritten by the application, and a rewrite by anyone else shows. */
// Each test damages the ledger, so each needs its own database
@DirtiesContext(classMode = DirtiesContext.ClassMode.BEFORE_EACH_TEST_METHOD)
class LedgerChainTest extends ApiTestSupport {

    @Autowired private LedgerVerifier verifier;
    @Autowired private LedgerJobs jobs;
    @Autowired private CheckpointStore checkpoints;

    /** Three movements between two new accounts: ten entries in all, with the two openings. */
    private User somePayments() {
        User asha = newUser("1000");
        User bina = newUser("500");
        pay(asha, PaymentType.WITHDRAW, "100", null, newKey());
        pay(asha, PaymentType.TRANSFER, "50", bina.getUsername(), newKey());
        pay(bina, PaymentType.DEPOSIT, "20", null, newKey());
        return asha;
    }

    private void assertProblem(String expected) {
        List<String> problems = verifier.verify().problems();
        assertTrue(problems.stream().anyMatch(problem -> problem.contains(expected)),
                "expected \"" + expected + "\" in " + problems);
    }

    @Test
    void anUntouchedLedgerVerifiesAndItsEndIsKeptOutside() {
        somePayments();

        LedgerVerifier.Report report = jobs.verifyAndCheckpoint();

        assertEquals(List.of(), report.problems());
        assertEquals(10, report.entries());
        List<Checkpoint> kept = checkpoints.read();
        assertEquals(1, kept.size());
        assertEquals(10, kept.getFirst().seq());
        assertEquals(report.headHash(), kept.getFirst().hash());

        jobs.verifyAndCheckpoint();
        assertEquals(1, checkpoints.read().size(), "nothing new to record");
    }

    @Test
    void theApplicationsAccountCannotChangeOrDeleteHistory() {
        somePayments();
        for (String sql : new String[]{
                "update ledger_entries set amount = 1 where seq = 1",
                "delete from ledger_entries where seq = 1",
                "truncate ledger_entries",
                "update transactions set amount = 1",
                "delete from transactions",
                "update audit_log set outcome = 'SUCCESS'",
                "delete from audit_log"}) {
            DataAccessException refused = assertThrows(DataAccessException.class, () -> jdbc.execute(sql), sql);
            assertTrue(refused.getMostSpecificCause().getMessage().contains("permission denied"),
                    refused.getMostSpecificCause().getMessage());
        }
    }

    @Test
    void theTriggerRefusesEvenTheOwner() {
        somePayments();
        for (String sql : new String[]{
                "update ledger_entries set amount = amount where seq = 1",
                "delete from audit_log"}) {
            DataAccessException refused = assertThrows(DataAccessException.class, () -> asOwner().execute(sql), sql);
            assertTrue(refused.getMostSpecificCause().getMessage().contains("append-only"),
                    refused.getMostSpecificCause().getMessage());
        }
    }

    @Test
    void anEntryThatDoesNotBalanceIsNeverSaved() {
        somePayments();

        DataAccessException refused = assertThrows(DataAccessException.class, () -> asOwner().execute("""
                insert into ledger_entries (seq, transaction_id, account_id, amount, created_at, prev_hash, hash)
                select 999, t.id, a.id, 5, now(), repeat('0', 64), repeat('f', 64)
                from (select max(id) as id from transactions) t,
                     (select id from accounts where code = 'OPENING') a"""));

        assertTrue(refused.getMostSpecificCause().getMessage().contains("does not balance"),
                refused.getMostSpecificCause().getMessage());
    }

    @Test
    void anEditedLedgerRowFailsVerification() {
        somePayments();

        tamper("ledger_entries", "update ledger_entries set amount = amount + 1 where seq = 3");

        assertProblem("Entry 3 was changed after it was written");
        assertFalse(jobs.verifyAndCheckpoint().intact());
        assertEquals(List.of(), checkpoints.read(), "a damaged chain is not checkpointed");
        assertEquals(1, jdbc.queryForObject(
                "select count(*) from audit_log where action = 'LEDGER_VERIFY_FAILED'", Integer.class));
    }

    @Test
    void anEditedTransactionFailsVerification() {
        somePayments();

        tamper("transactions", "update transactions set payee_id = null, type = 'WITHDRAW', payer_id = "
                + "(select id from users limit 1) where id = (select min(id) from transactions)");

        assertProblem("was changed after it was written");
    }

    @Test
    void aRemovedRowFailsVerification() {
        somePayments();

        tamper("ledger_entries", "delete from ledger_entries where seq = 4");

        assertProblem("Entry 4 is missing");
    }

    @Test
    void anEditedBalanceFailsVerification() {
        User asha = somePayments();

        asOwner().update("update accounts set balance = balance + 1000 where user_id = ?", asha.getId());

        assertProblem("differs from its entries");
    }

    @Test
    void rewritingTheWholeChainIsCaughtByTheCheckpointOutside() {
        somePayments();
        jobs.verifyAndCheckpoint();

        // Someone who controls the database changes the last payment and recomputes every hash after it
        tamper("transactions", "update transactions set amount = 2000 where id = (select max(id) from transactions)");
        tamper("ledger_entries", "update ledger_entries set amount = sign(amount) * 2000 "
                + "where transaction_id = (select max(id) from transactions)");
        asOwner().update("update accounts set balance = (select coalesce(sum(amount), 0) from ledger_entries l "
                + "where l.account_id = accounts.id) where user_id is not null");
        rehash();

        assertEquals(List.of("Entry 10 differs from the checkpoint kept outside"), verifier.verify().problems(),
                "everything inside the database agrees; only the copy outside does not");
    }

    @Test
    void cuttingOffTheEndIsCaughtByTheCheckpointOutside() {
        somePayments();
        jobs.verifyAndCheckpoint();

        tamper("ledger_entries", "delete from ledger_entries where seq > 8");
        asOwner().update("update ledger_head set last_seq = 8, "
                + "last_hash = (select hash from ledger_entries where seq = 8)");

        assertProblem("names entry 10, which is not there");
    }

    /* Recomputes the chain the way an attacker with the source code could. */
    private void rehash() {
        String previous = LedgerRow.START;
        List<LedgerRow> rows = asOwner().query("""
                        select l.seq, l.transaction_id, t.reference_id, t.type, t.payer_id, t.payee_id,
                               l.account_id, t.currency, l.amount, l.balance_after, l.created_at
                        from ledger_entries l join transactions t on t.id = l.transaction_id order by l.seq""",
                (row, n) -> new LedgerRow(row.getLong(1), row.getLong(2), row.getString(3), row.getString(4),
                        row.getObject(5, Long.class), row.getObject(6, Long.class), row.getLong(7),
                        row.getString(8), row.getBigDecimal(9), row.getObject(10, BigDecimal.class),
                        instant(row.getObject(11, OffsetDateTime.class)), null));
        for (LedgerRow row : rows) {
            LedgerRow linked = new LedgerRow(row.seq(), row.transactionId(), row.reference(), row.type(),
                    row.payerId(), row.payeeId(), row.accountId(), row.currency(), row.amount(),
                    row.balanceAfter(), row.createdAt(), previous);
            tamper("ledger_entries", "update ledger_entries set prev_hash = ?, hash = ? where seq = ?",
                    previous, linked.hash(), row.seq());
            previous = linked.hash();
        }
        asOwner().update("update ledger_head set last_hash = ?", previous);
    }

    private static Instant instant(OffsetDateTime time) {
        return time.toInstant();
    }
}
