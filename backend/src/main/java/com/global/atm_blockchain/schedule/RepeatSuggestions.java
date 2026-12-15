package com.global.atm_blockchain.schedule;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

import javax.sql.DataSource;
import java.sql.Timestamp;
import java.time.YearMonth;
import java.time.ZoneId;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.stream.Collectors;

/** Repeating transfers of one person, found and left out if a schedule for them is already on. */
@Service
public class RepeatSuggestions {

    private final JdbcTemplate jdbc;

    public RepeatSuggestions(DataSource dataSource) {
        this.jdbc = new JdbcTemplate(dataSource);
    }

    public List<RepeatFinder.Suggestion> of(String username) {
        ZoneId zone = ZoneId.systemDefault();
        YearMonth now = YearMonth.now(zone);
        // Three months running that can end this month need the three before it as well
        Timestamp since = Timestamp.from(now.minusMonths(RepeatFinder.MONTHS).atDay(1).atStartOfDay(zone).toInstant());
        List<RepeatFinder.Payment> payments = jdbc.query("""
                        select p.username, t.amount, t.created_at
                        from transactions t join users p on p.id = t.payee_id
                        where t.type = 'TRANSFER' and t.created_at >= ?
                          and t.payer_id = (select id from users where username = ?)""",
                (row, n) -> new RepeatFinder.Payment(row.getString("username"), row.getBigDecimal("amount"),
                        row.getTimestamp("created_at").toInstant().atZone(zone).toLocalDate()),
                since, username);
        Set<String> alreadyScheduled = jdbc.queryForList("""
                        select target_address from scheduled_transactions
                        where user_id = (select id from users where username = ?) and active
                          and type = 'TRANSFER' and target_address is not null""",
                String.class, username).stream().map(name -> name.toLowerCase(Locale.ROOT)).collect(Collectors.toSet());
        return RepeatFinder.find(payments, now).stream()
                .filter(suggestion -> !alreadyScheduled.contains(suggestion.recipient().toLowerCase(Locale.ROOT)))
                .toList();
    }
}
