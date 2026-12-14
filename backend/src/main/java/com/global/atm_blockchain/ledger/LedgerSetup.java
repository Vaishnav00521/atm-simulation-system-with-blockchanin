package com.global.atm_blockchain.ledger;

import com.global.atm_blockchain.account.Money;
import com.global.atm_blockchain.config.properties.AppProperties;
import jakarta.annotation.PostConstruct;
import org.springframework.boot.sql.init.dependency.DependsOnDatabaseInitialization;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

import javax.sql.DataSource;
import java.util.List;

/**
 * Before any request is served: opens the bank's own accounts, refuses a database kept in
 * another currency, and in production refuses an account that could rewrite history.
 */
@Component
@DependsOnDatabaseInitialization
public class LedgerSetup {

    /** Where deposits come from and withdrawals go. */
    public static final String CASH = "CASH";
    /** Where the starting play money comes from. */
    public static final String OPENING = "OPENING";

    private static final List<String> APPEND_ONLY = List.of("ledger_entries", "transactions", "audit_log");

    private final JdbcTemplate jdbc;
    private final Money money;
    private final boolean production;

    public LedgerSetup(DataSource dataSource, Money money, AppProperties properties) {
        this.jdbc = new JdbcTemplate(dataSource);
        this.money = money;
        this.production = properties.security().requireSecrets();
    }

    @PostConstruct
    void prepare() {
        requireSameCurrency();
        if (production) {
            requireRestrictedUser();
        }
        for (String code : List.of(CASH, OPENING)) {
            jdbc.update("insert into accounts (code, currency) values (?, ?) on conflict do nothing",
                    code, money.currency());
        }
    }

    /* Changing APP_CURRENCY would silently relabel every balance. */
    private void requireSameCurrency() {
        List<String> others = jdbc.queryForList("select distinct currency from accounts where currency <> ?",
                String.class, money.currency());
        if (!others.isEmpty()) {
            throw new IllegalStateException("This database keeps money in " + String.join(", ", others)
                    + ", but APP_CURRENCY is " + money.currency() + ". Nothing was changed.");
        }
    }

    private void requireRestrictedUser() {
        for (String table : APPEND_ONLY) {
            if (Boolean.TRUE.equals(jdbc.queryForObject(
                    "select has_table_privilege(current_user, ?, 'UPDATE, DELETE, TRUNCATE')",
                    Boolean.class, table))) {
                throw new IllegalStateException("The database account of the application (DB_USER) can change "
                        + table + ". Sign in as the low-privilege account made by backend/db/init/01-app-user.sql, "
                        + "and give the owner's account only to the migrations (DB_OWNER_USER).");
            }
        }
    }
}
