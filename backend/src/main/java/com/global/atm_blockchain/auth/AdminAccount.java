package com.global.atm_blockchain.auth;

import com.global.atm_blockchain.config.properties.AuthProperties;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

import javax.sql.DataSource;

/**
 * The one administrator is named by ADMIN_USERNAME. The setting is the truth: at startup that
 * account is made ADMIN and every other account USER.
 */
@Component
public class AdminAccount implements ApplicationRunner {

    private static final Logger log = LoggerFactory.getLogger(AdminAccount.class);

    private final JdbcTemplate jdbc;
    private final String username;

    public AdminAccount(DataSource dataSource, AuthProperties properties) {
        this.jdbc = new JdbcTemplate(dataSource);
        this.username = properties.adminUsername().strip();
    }

    @Override
    public void run(ApplicationArguments args) {
        apply();
    }

    public void apply() {
        jdbc.update("update users set role = 'USER' where role = 'ADMIN' and lower(username) <> lower(?)", username);
        if (username.isEmpty()) {
            return;
        }
        if (jdbc.update("update users set role = 'ADMIN' where lower(username) = lower(?)", username) == 0) {
            log.warn("ADMIN_USERNAME names an account that does not exist. Register it with the setting empty, "
                    + "then set it and restart.");
        }
    }

    /**
     * True for the configured name. It may not be registered while the setting is on, or
     * whoever got there first would become the administrator at the next start.
     */
    public boolean reserves(String candidate) {
        return !username.isEmpty() && username.equalsIgnoreCase(candidate);
    }
}
