package com.global.atm_blockchain.ledger;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

import javax.sql.DataSource;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** Recomputes the whole chain and compares it, the balances and the checkpoints. */
@Component
public class LedgerVerifier {

    private static final int MAX_PROBLEMS = 20;

    public record Report(long entries, String headHash, List<String> problems) {
        public boolean intact() {
            return problems.isEmpty();
        }
    }

    private final JdbcTemplate jdbc;
    private final CheckpointStore checkpoints;
    private final TransactionTemplate snapshot;

    public LedgerVerifier(DataSource dataSource, CheckpointStore checkpoints,
                          PlatformTransactionManager transactionManager) {
        this.jdbc = new JdbcTemplate(dataSource);
        this.jdbc.setFetchSize(500);
        this.checkpoints = checkpoints;
        // One view of the database throughout, so that payments made meanwhile do not look like damage
        this.snapshot = new TransactionTemplate(transactionManager);
        this.snapshot.setIsolationLevel(TransactionDefinition.ISOLATION_REPEATABLE_READ);
        this.snapshot.setReadOnly(true);
    }

    public Report verify() {
        return snapshot.execute(status -> check());
    }

    private Report check() {
        Problems problems = new Problems();
        Map<Long, String> expected = new HashMap<>();
        List<Checkpoint> outside = readCheckpoints(problems);
        outside.forEach(checkpoint -> expected.put(checkpoint.seq(), checkpoint.hash()));

        Chain chain = new Chain();
        jdbc.query("""
                        select l.seq, l.transaction_id, t.reference_id, t.type, t.payer_id, t.payee_id,
                               l.account_id, t.currency, l.amount, l.balance_after, l.created_at,
                               l.prev_hash, l.hash
                        from ledger_entries l join transactions t on t.id = l.transaction_id
                        order by l.seq""",
                (ResultSet row) -> {
                    LedgerRow entry = read(row);
                    String stored = row.getString("hash");
                    if (entry.seq() != chain.seq + 1) {
                        problems.add("Entry " + (chain.seq + 1) + " is missing");
                    }
                    if (!entry.prevHash().equals(chain.hash)) {
                        problems.add("Entry " + entry.seq() + " does not follow the one before it");
                    }
                    if (!entry.hash().equals(stored)) {
                        problems.add("Entry " + entry.seq() + " was changed after it was written");
                    }
                    String checkpointed = expected.remove(entry.seq());
                    if (checkpointed != null && !checkpointed.equals(stored)) {
                        problems.add("Entry " + entry.seq() + " differs from the checkpoint kept outside");
                    }
                    chain.seq = entry.seq();
                    chain.hash = stored;
                    chain.count++;
                });

        expected.keySet().stream().sorted().findFirst().ifPresent(seq ->
                problems.add("The checkpoint kept outside names entry " + seq + ", which is not there"));
        jdbc.query("select last_seq, last_hash from ledger_head where id = 1", (ResultSet row) -> {
            if (row.getLong("last_seq") != chain.seq || !row.getString("last_hash").equals(chain.hash)) {
                problems.add("The end of the chain does not match its recorded head");
            }
        });
        // Every movement has two sides of the stated amount that cancel out
        jdbc.query("""
                        select t.id from transactions t left join ledger_entries l on l.transaction_id = t.id
                        group by t.id, t.amount
                        having count(l.seq) <> 2 or sum(l.amount) <> 0 or max(l.amount) <> t.amount
                        limit 20""",
                (ResultSet row) -> problems.add("Transaction " + row.getLong("id") + " does not balance"));
        jdbc.query("""
                        select a.id from accounts a left join ledger_entries l on l.account_id = a.id
                        where a.user_id is not null
                        group by a.id, a.balance
                        having a.balance <> coalesce(sum(l.amount), 0)
                        limit 20""",
                (ResultSet row) -> problems.add(
                        "The balance of account " + row.getLong("id") + " differs from its entries"));

        return new Report(chain.count, chain.hash, List.copyOf(problems.found));
    }

    private List<Checkpoint> readCheckpoints(Problems problems) {
        try {
            return checkpoints.read();
        } catch (RuntimeException unreadable) {
            problems.add("The checkpoints kept outside cannot be read: " + unreadable.getMessage());
            return List.of();
        }
    }

    private static LedgerRow read(ResultSet row) throws SQLException {
        return new LedgerRow(
                row.getLong("seq"),
                row.getLong("transaction_id"),
                row.getString("reference_id"),
                row.getString("type"),
                row.getObject("payer_id", Long.class),
                row.getObject("payee_id", Long.class),
                row.getLong("account_id"),
                row.getString("currency"),
                row.getBigDecimal("amount"),
                row.getBigDecimal("balance_after"),
                row.getObject("created_at", OffsetDateTime.class).toInstant(),
                row.getString("prev_hash"));
    }

    private static final class Chain {
        private long seq;
        private String hash = LedgerRow.START;
        private long count;
    }

    private static final class Problems {
        private final List<String> found = new ArrayList<>();

        private void add(String problem) {
            if (found.size() < MAX_PROBLEMS) {
                found.add(problem);
            }
        }
    }
}
