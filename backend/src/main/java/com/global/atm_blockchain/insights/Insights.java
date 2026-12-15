package com.global.atm_blockchain.insights;

import com.global.atm_blockchain.account.Money;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

import javax.sql.DataSource;
import java.math.BigDecimal;
import java.sql.Timestamp;
import java.time.YearMonth;
import java.time.ZoneId;
import java.util.List;

/**
 * What happened to one person's money in a month, read from the transactions. It only reads, and
 * only the rows the person is a party to. Months run from the first to the last day in the
 * server's time zone, like the rest of the application.
 */
@Service
public class Insights {

    /** direction is IN or OUT, from the person's side. */
    public record TypeLine(String type, String direction, long count, BigDecimal total) {}

    /** What was sent to and received from one other person over transfers. */
    public record Counterparty(String username, BigDecimal sent, BigDecimal received, long count) {}

    public record Previous(String month, BigDecimal moneyIn, BigDecimal moneyOut) {}

    public record Month(String month, String currency, BigDecimal moneyIn, BigDecimal moneyOut, BigDecimal net,
                        List<TypeLine> byType, List<Counterparty> topCounterparties,
                        Previous previous, BigDecimal inChange, BigDecimal outChange) {}

    private static final int TOP = 5;

    private final JdbcTemplate jdbc;
    private final Money money;

    public Insights(DataSource dataSource, Money money) {
        this.jdbc = new JdbcTemplate(dataSource);
        this.money = money;
    }

    public Month monthly(long userId, YearMonth month) {
        Timestamp from = start(month);
        Timestamp to = start(month.plusMonths(1));
        List<TypeLine> byType = jdbc.query("""
                        select t.type, case when t.payee_id = ? then 'IN' else 'OUT' end as direction,
                               count(*) as n, sum(t.amount) as total
                        from transactions t
                        where (t.payer_id = ? or t.payee_id = ?) and t.created_at >= ? and t.created_at < ?
                        group by t.type, direction order by direction desc, total desc, t.type""",
                (row, n) -> new TypeLine(row.getString("type"), row.getString("direction"), row.getLong("n"),
                        Money.format(row.getBigDecimal("total"))),
                userId, userId, userId, from, to);
        List<Counterparty> top = jdbc.query("""
                        select o.username,
                               coalesce(sum(t.amount) filter (where t.payer_id = ?), 0) as sent,
                               coalesce(sum(t.amount) filter (where t.payee_id = ?), 0) as received,
                               count(*) as n
                        from transactions t
                        join users o on o.id = case when t.payer_id = ? then t.payee_id else t.payer_id end
                        where t.type = 'TRANSFER' and (t.payer_id = ? or t.payee_id = ?)
                          and t.created_at >= ? and t.created_at < ?
                        group by o.username order by sum(t.amount) desc, o.username limit ?""",
                (row, n) -> new Counterparty(row.getString("username"), Money.format(row.getBigDecimal("sent")),
                        Money.format(row.getBigDecimal("received")), row.getLong("n")),
                userId, userId, userId, userId, userId, from, to, TOP);

        BigDecimal in = sum(byType, "IN");
        BigDecimal out = sum(byType, "OUT");
        YearMonth earlier = month.minusMonths(1);
        List<TypeLine> before = totalsOf(userId, earlier);
        BigDecimal beforeIn = sum(before, "IN");
        BigDecimal beforeOut = sum(before, "OUT");
        return new Month(month.toString(), money.currency(), in, out, in.subtract(out), byType, top,
                new Previous(earlier.toString(), beforeIn, beforeOut), in.subtract(beforeIn), out.subtract(beforeOut));
    }

    private List<TypeLine> totalsOf(long userId, YearMonth month) {
        return jdbc.query("""
                        select 'ALL' as type, case when t.payee_id = ? then 'IN' else 'OUT' end as direction,
                               count(*) as n, sum(t.amount) as total
                        from transactions t
                        where (t.payer_id = ? or t.payee_id = ?) and t.created_at >= ? and t.created_at < ?
                        group by direction""",
                (row, n) -> new TypeLine(row.getString("type"), row.getString("direction"), row.getLong("n"),
                        Money.format(row.getBigDecimal("total"))),
                userId, userId, userId, start(month), start(month.plusMonths(1)));
    }

    private static BigDecimal sum(List<TypeLine> lines, String direction) {
        return lines.stream().filter(line -> line.direction().equals(direction))
                .map(TypeLine::total).reduce(Money.format(BigDecimal.ZERO), BigDecimal::add);
    }

    private static Timestamp start(YearMonth month) {
        return Timestamp.from(month.atDay(1).atStartOfDay(ZoneId.systemDefault()).toInstant());
    }
}
