package com.global.atm_blockchain.security;

import com.global.atm_blockchain.AtmBlockchainApplication;
import com.global.atm_blockchain.support.TestDatabase;
import org.junit.jupiter.api.Test;
import org.springframework.boot.SpringApplication;
import org.springframework.context.ConfigurableApplicationContext;

import java.util.Base64;

import static org.junit.jupiter.api.Assertions.*;

class StartupSecretsTest {

    private static final String JWT = "--jwt.secret=" + Base64.getEncoder().encodeToString(new byte[64]);
    private static final String VAULT = "--vault.aes-key=" + Base64.getEncoder().encodeToString(new byte[32]);

    private static ConfigurableApplicationContext start(String profiles, String jwt, String vault) {
        return SpringApplication.run(AtmBlockchainApplication.class,
                "--spring.profiles.active=" + profiles, "--server.port=0", jwt, vault);
    }

    private static void assertStartupFails(String expected, String profiles, String jwt, String vault) {
        Throwable error = assertThrows(Exception.class, () -> start(profiles, jwt, vault).close());
        while (error.getCause() != null) {
            error = error.getCause();
        }
        assertTrue(error.getMessage().contains(expected), error.getMessage());
    }

    @Test
    void productionRefusesToStartWithoutSecrets() {
        assertStartupFails("JWT_SECRET is not set", "prod,test", "--jwt.secret=", VAULT);
        assertStartupFails("VAULT_AES_KEY is not set", "prod,test", JWT, "--vault.aes-key=");
    }

    @Test
    void oldMysqlProfileNameIsProduction() {
        assertStartupFails("JWT_SECRET is not set", "mysql,test", "--jwt.secret=", VAULT);
    }

    @Test
    void aKeyThatIsNotBase64Of256BitsIsRefused() {
        assertStartupFails("Base64 of exactly 32 bytes", "test", JWT, "--vault.aes-key=too-short");
    }

    @Test
    void productionRefusesAWildcardOrigin() {
        Throwable error = assertThrows(Exception.class, () -> SpringApplication.run(AtmBlockchainApplication.class,
                "--spring.profiles.active=prod,test", "--server.port=0", JWT, VAULT,
                "--app.cors.allowed-origins=https://*.example.com").close());
        while (error.getCause() != null) {
            error = error.getCause();
        }
        assertTrue(error.getMessage().contains("exact https origins"), error.getMessage());
    }

    @Test
    void productionRefusesADatabaseAccountThatCouldRewriteTheLedger() {
        Throwable error = assertThrows(Exception.class, () -> SpringApplication.run(AtmBlockchainApplication.class,
                "--spring.profiles.active=prod,test", "--server.port=0", JWT, VAULT,
                "--test.database.app-user=" + TestDatabase.OWNER).close());
        while (error.getCause() != null) {
            error = error.getCause();
        }
        assertTrue(error.getMessage().contains("can change ledger_entries"), error.getMessage());
    }

    @Test
    void productionStartsWhenSecretsAreSet() {
        try (ConfigurableApplicationContext context = start("prod,test", JWT, VAULT)) {
            assertTrue(context.isRunning());
        }
    }
}
