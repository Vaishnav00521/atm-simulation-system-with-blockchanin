package com.global.atm_blockchain.security;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

import javax.sql.DataSource;
import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.List;

/**
 * Looks after the encrypted columns of the users table as a whole: refuses a key that
 * cannot read the data, and at startup re-encrypts anything written with the previous
 * key or stored as plain text.
 */
@Component
public class EncryptedColumns implements ApplicationRunner {

    private static final Logger log = LoggerFactory.getLogger(EncryptedColumns.class);
    private static final List<String> COLUMNS = List.of("account_number", "wallet_address", "totp_secret");
    private static final int SAMPLE = 5;

    private final ColumnKeys keys;
    private final JdbcTemplate jdbc;

    public EncryptedColumns(ColumnKeys keys, DataSource dataSource) {
        this.keys = keys;
        this.jdbc = new JdbcTemplate(dataSource);
    }

    /**
     * Runs before the database is migrated, so that a wrong key leaves it as it was
     * (and the previous version of the application still able to use it).
     */
    public void requireKeyMatchesData(DataSource dataSource) {
        List<String> samples = new ArrayList<>();
        try (Connection connection = dataSource.getConnection();
             Statement statement = connection.createStatement();
             ResultSet rows = statement.executeQuery(
                     "select account_number from users where account_number is not null")) {
            while (rows.next() && samples.size() < SAMPLE) {
                String value = rows.getString(1);
                if (ColumnCipher.looksEncrypted(value)) {
                    samples.add(value);
                }
            }
        } catch (SQLException newDatabase) {
            return; // no users table yet
        }
        if (!samples.isEmpty() && samples.stream().allMatch(value -> keys.read(value).isEmpty())) {
            throw new IllegalStateException("VAULT_AES_KEY does not match the data in this database. "
                    + "Nothing was changed. Set the key that wrote it, or put that key in "
                    + "VAULT_AES_KEY_PREVIOUS to move to a new one.");
        }
    }

    @Override
    public void run(ApplicationArguments args) {
        reencrypt();
    }

    /** @return how many values were rewritten */
    public int reencrypt() {
        int rewritten = 0;
        for (String column : COLUMNS) {
            var rows = jdbc.queryForList("select id, " + column + " as current_value from users where "
                    + column + " is not null and " + column + " <> ''");
            for (var row : rows) {
                String stored = (String) row.get("current_value");
                String plain = readForRewrite(stored);
                if (plain != null) {
                    jdbc.update("update users set " + column + " = ? where id = ? and " + column + " = ?",
                            keys.current().encrypt(plain), row.get("id"), stored);
                    rewritten++;
                }
            }
        }
        if (rewritten > 0) {
            log.info("Encrypted {} column values with the current key", rewritten);
        }
        return rewritten;
    }

    /** The plain value if it needs rewriting, otherwise null. */
    private String readForRewrite(String stored) {
        if (!ColumnCipher.looksEncrypted(stored)) {
            return stored;
        }
        try {
            keys.current().decrypt(stored);
            return null;
        } catch (SecurityException notCurrent) {
            String plain = keys.previous().map(previous -> {
                try {
                    return previous.decrypt(stored);
                } catch (SecurityException e) {
                    return null;
                }
            }).orElse(null);
            if (plain == null) {
                log.error("A stored value could not be read with any configured key; left as it is");
            }
            return plain;
        }
    }
}
