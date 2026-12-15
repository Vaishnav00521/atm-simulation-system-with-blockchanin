package com.global.atm_blockchain.ledger;

import com.global.atm_blockchain.payment.Transaction;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import javax.sql.DataSource;
import java.math.BigDecimal;
import java.time.ZoneOffset;
import java.util.List;

/** The only code that writes ledger entries. */
@Component
public class LedgerWriter {

    /** @param balanceAfter null on the bank's side */
    public record Side(long accountId, BigDecimal amount, BigDecimal balanceAfter) {}

    private record Head(long seq, String hash) {}

    private final JdbcTemplate jdbc;

    public LedgerWriter(DataSource dataSource) {
        this.jdbc = new JdbcTemplate(dataSource);
    }

    /**
     * Appends the sides of one transaction to the chain. The head stays locked until the
     * caller's transaction ends, so call this last: every other payment waits here.
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public void post(Transaction transaction, List<Side> sides) {
        Head head = jdbc.queryForObject("select last_seq, last_hash from ledger_head where id = 1 for update",
                (row, n) -> new Head(row.getLong("last_seq"), row.getString("last_hash")));
        long seq = head.seq();
        String previous = head.hash();
        for (Side side : sides) {
            LedgerRow row = new LedgerRow(++seq, transaction.getId(), transaction.getReferenceId(),
                    transaction.getType(), transaction.getPayerId(), transaction.getPayeeId(), side.accountId(),
                    transaction.getCurrency(), side.amount(), side.balanceAfter(), transaction.getCreatedAt(),
                    previous);
            previous = row.hash();
            jdbc.update("""
                            insert into ledger_entries
                                (seq, transaction_id, account_id, amount, balance_after, created_at, prev_hash, hash)
                            values (?, ?, ?, ?, ?, ?, ?, ?)""",
                    row.seq(), row.transactionId(), row.accountId(), row.amount(), row.balanceAfter(),
                    row.createdAt().atOffset(ZoneOffset.UTC), row.prevHash(), previous);
        }
        jdbc.update("update ledger_head set last_seq = ?, last_hash = ? where id = 1", seq, previous);
    }
}
