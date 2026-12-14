package com.global.atm_blockchain;

import com.global.atm_blockchain.auth.Passkey;
import com.global.atm_blockchain.auth.PasskeyRepository;
import com.global.atm_blockchain.account.AccountService;
import com.global.atm_blockchain.account.CurrencyCode;
import com.global.atm_blockchain.account.RegistrationService;
import com.global.atm_blockchain.model.User;
import com.global.atm_blockchain.payment.PaymentCommand;
import com.global.atm_blockchain.payment.PaymentService;
import com.global.atm_blockchain.payment.PaymentType;
import com.global.atm_blockchain.repository.UserRepository;
import com.global.atm_blockchain.security.ColumnCipher;
import com.global.atm_blockchain.security.EncryptedColumns;
import org.junit.jupiter.api.Test;
import org.springframework.boot.SpringApplication;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.core.io.ClassPathResource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.init.ResourceDatabasePopulator;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.testcontainers.containers.MySQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

/**
 * The migrations on a real MySQL, then Hibernate's schema check (ddl-auto=validate) on top.
 * Covers a new database and the two kinds of database created before Flyway.
 * Skipped when Docker is not available.
 */
@Testcontainers(disabledWithoutDocker = true)
class MySqlMigrationTest {

    @Container
    static final MySQLContainer<?> MYSQL = new MySQLContainer<>("mysql:8.0")
            .withUsername("root")
            .withPassword("test-only-password");

    /** Larger than a tinyblob, about the size of an RSA passkey. */
    private static final byte[] LARGE_KEY = new byte[300];
    /** A second dummy key, standing for the one that was in use before. */
    private static final String OTHER_KEY = "fedcba9876543210fedcba9876543210";

    @Test
    void newDatabase() {
        String url = createDatabase("fresh", null);
        try (ConfigurableApplicationContext app = start(url)) {
            assertMigratedAndUsable(app, "newcomer");
        }
        // A restart must accept the schema as it is
        start(url).close();
    }

    @Test
    void databaseCreatedByHibernateBeforeFlyway() {
        String url = createDatabase("hibernate", "legacy/hibernate-schema.sql");
        insertLegacyData(url);
        jdbc(url).update("insert into scheduled_transactions (user_id, type, currency, amount, active, "
                + "next_execution_time) select id, 'WITHDRAW', 'USD', -500, 1, now() from users where username = 'old'");
        jdbc(url).update("update users set webauthn_credential_id = 'cred', webauthn_public_key = 'key', "
                + "webauthn_sign_count = 7 where username = 'old'");

        try (ConfigurableApplicationContext app = start(url)) {
            assertLegacyDataMoved(app);
            // The passkey has moved to its own table, still bound to the username as before
            assertEquals(1, count(app, "select count(*) from webauthn_credentials c join users u on u.id = c.user_id "
                    + "where u.username = 'old' and c.credential_id = 'cred' and c.public_key = 'key' "
                    + "and c.sign_count = 7 and u.webauthn_user_handle = 'old'"));
            assertEquals(0, count(app, "select count(*) from information_schema.columns where "
                    + "table_schema = database() and table_name = 'users' and column_name like 'webauthn_public%'"));
            assertEquals(0, count(app, "select count(*) from scheduled_transactions where active = 1"),
                    "schedules that never ran must not start running after the upgrade");
            assertMigratedAndUsable(app, "newcomer");
        }
    }

    @Test
    void databaseFromTheFirstRelease() {
        String url = createDatabase("first_release", "legacy/first-release-schema.sql");
        insertLegacyData(url);

        try (ConfigurableApplicationContext app = start(url)) {
            assertLegacyDataMoved(app);
            assertMigratedAndUsable(app, "newcomer");
        }
    }

    @Test
    void aWrongKeyStopsStartupBeforeTheDatabaseIsTouched() {
        String url = createDatabase("wrong_key", "legacy/hibernate-schema.sql");
        jdbc(url).update("insert into users (username, password, account_number) values ('old', 'x', ?)",
                ColumnCipher.of(OTHER_KEY, "test").encrypt("1234567890"));

        Throwable error = assertThrows(Exception.class, () -> start(url).close());
        while (error.getCause() != null) {
            error = error.getCause();
        }

        assertTrue(error.getMessage().startsWith("VAULT_AES_KEY does not match"), error.getMessage());
        assertEquals(0, jdbc(url).queryForObject("select count(*) from information_schema.tables "
                + "where table_schema = database() and table_name = 'flyway_schema_history'", Integer.class));
    }

    @Test
    void valuesUnderThePreviousKeyOrInPlainTextAreEncryptedWithTheCurrentOne() {
        String url = createDatabase("rotation", "legacy/hibernate-schema.sql");
        jdbc(url).update("insert into users (username, password, account_number, wallet_address) "
                        + "values ('rotated', 'x', ?, '0xplainwallet')",
                ColumnCipher.of(OTHER_KEY, "test").encrypt("1234567890"));

        try (ConfigurableApplicationContext app = start(url, "--vault.previous-aes-key=" + OTHER_KEY)) {
            User user = app.getBean(UserRepository.class).findByUsername("rotated").orElseThrow();
            assertEquals("1234567890", user.getAccountNumber());
            assertEquals("0xplainwallet", user.getWalletAddress());
        }
        // The previous key can now be dropped
        try (ConfigurableApplicationContext app = start(url)) {
            assertEquals("1234567890",
                    app.getBean(UserRepository.class).findByUsername("rotated").orElseThrow().getAccountNumber());
            assertEquals(0, app.getBean(EncryptedColumns.class).reencrypt());
        }
    }

    private static void insertLegacyData(String url) {
        JdbcTemplate db = jdbc(url);
        // Floating-point noise, as repeated arithmetic on doubles leaves it
        db.update("insert into users (username, password, balance, fiat_balance, crypto_balance) "
                + "values ('old', 'x', 10.50, 14999.999999999998, 2.4000000000000004)");
        db.update("insert into users (username, password, fiat_balance, crypto_balance) "
                + "values ('broken', 'x', null, -1)");
        // Written by the removed server-rendered pages: no currency and no status
        db.update("insert into transactions (type, amount, timestamp, user_id) "
                + "select 'WITHDRAW', 25, now(), id from users where username = 'old'");
    }

    private static void assertLegacyDataMoved(ConfigurableApplicationContext app) {
        AccountService accounts = app.getBean(AccountService.class);
        User old = app.getBean(UserRepository.class).findByUsername("old").orElseThrow();
        User broken = app.getBean(UserRepository.class).findByUsername("broken").orElseThrow();

        assertEquals(new BigDecimal("15000.00"), accounts.balance(old.getId(), CurrencyCode.USD));
        assertEquals(new BigDecimal("2.40"), accounts.balance(old.getId(), CurrencyCode.ETH));
        assertEquals(new BigDecimal("0.00"), accounts.balance(broken.getId(), CurrencyCode.USD));
        assertEquals(new BigDecimal("0.00"), accounts.balance(broken.getId(), CurrencyCode.ETH));

        // The originals are kept, including the column that was not moved
        assertEquals(1, count(app, "select count(*) from legacy_user_balances where balance = 10.50 "
                + "and fiat_balance > 14999.9 and crypto_balance > 2.39"));
        assertEquals(1, count(app, "select count(*) from legacy_user_balances where crypto_balance = -1"));

        assertEquals(1, count(app, "select count(*) from transactions where type = 'WITHDRAW' "
                + "and currency = 'USD' and status = 'SUCCESS' and direction = 'OUT'"));
        assertEquals(2, count(app, "select count(*) from transactions where type = 'OPENING'"));
        assertLedgerMatches(app);
    }

    private static void assertMigratedAndUsable(ConfigurableApplicationContext app, String username) {
        List<String> versions = app.getBean(JdbcTemplate.class).queryForList(
                "select version from flyway_schema_history where success = 1 and version <> '0' order by installed_rank",
                String.class);
        assertEquals(List.of("1", "2", "3", "4", "5", "6", "7", "8", "9", "10"), versions);
        assertEquals(0, count(app, "select count(*) from information_schema.columns where table_schema = database() "
                + "and table_name = 'users' and column_name in ('balance', 'fiat_balance', 'crypto_balance')"));

        UserRepository users = app.getBean(UserRepository.class);
        User user = new User();
        user.setUsername(username);
        user.setPassword("x");
        user.setWalletAddress("0xabc123");
        app.getBean(RegistrationService.class).register(user, Map.of(CurrencyCode.USD, new BigDecimal("100")));

        User saved = users.findByUsername(username).orElseThrow();
        PasskeyRepository passkeys = app.getBean(PasskeyRepository.class);
        passkeys.save(new Passkey(saved, LARGE_KEY, LARGE_KEY, 0, "Windows Hello"));
        assertArrayEquals(LARGE_KEY, passkeys.findByCredentialId(LARGE_KEY).orElseThrow().getPublicKey());
        assertEquals("0xabc123", saved.getWalletAddress());

        PaymentService payments = app.getBean(PaymentService.class);
        String amount = "12.34";
        PaymentCommand withdraw = new PaymentCommand(username, PaymentType.WITHDRAW, CurrencyCode.USD,
                new BigDecimal(amount), null, "key-1", "test");
        assertFalse(payments.execute(withdraw).replayed());
        assertTrue(payments.execute(withdraw).replayed());
        assertEquals(new BigDecimal("87.66"),
                app.getBean(AccountService.class).balance(saved.getId(), CurrencyCode.USD));
        assertLedgerMatches(app);
    }

    private static void assertLedgerMatches(ConfigurableApplicationContext app) {
        assertEquals(0, count(app, "select count(*) from accounts a where a.balance <> "
                + "(select coalesce(sum(l.amount), 0) from ledger_entries l where l.account_id = a.id)"));
    }

    private static int count(ConfigurableApplicationContext app, String sql) {
        return app.getBean(JdbcTemplate.class).queryForObject(sql, Integer.class);
    }

    private static ConfigurableApplicationContext start(String url, String... extra) {
        List<String> args = new ArrayList<>(List.of(
                "--spring.profiles.active=prod,test",
                "--server.port=0",
                "--spring.datasource.url=" + url,
                "--spring.datasource.driver-class-name=com.mysql.cj.jdbc.Driver",
                "--spring.datasource.username=" + MYSQL.getUsername(),
                "--spring.datasource.password=" + MYSQL.getPassword(),
                "--jwt.secret=" + Base64.getEncoder().encodeToString(new byte[64]),
                "--vault.aes-key=0123456789abcdef0123456789abcdef"));
        args.addAll(List.of(extra));
        return SpringApplication.run(AtmBlockchainApplication.class, args.toArray(String[]::new));
    }

    private static JdbcTemplate jdbc(String url) {
        return new JdbcTemplate(new DriverManagerDataSource(url, MYSQL.getUsername(), MYSQL.getPassword()));
    }

    private static String createDatabase(String name, String script) {
        jdbc(MYSQL.getJdbcUrl()).execute("create database " + name);
        String url = MYSQL.getJdbcUrl().replace("/" + MYSQL.getDatabaseName(), "/" + name);
        if (script != null) {
            new ResourceDatabasePopulator(new ClassPathResource(script))
                    .execute(new DriverManagerDataSource(url, MYSQL.getUsername(), MYSQL.getPassword()));
        }
        return url;
    }
}
