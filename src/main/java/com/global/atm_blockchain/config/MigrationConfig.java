package com.global.atm_blockchain.config;

import com.global.atm_blockchain.security.EncryptedColumns;
import com.global.atm_blockchain.util.JwtUtil;
import org.springframework.boot.autoconfigure.flyway.FlywayMigrationStrategy;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
public class MigrationConfig {

    /**
     * Migrations can drop columns, so everything that could stop startup afterwards is
     * checked first. Asking for JwtUtil here builds it, which validates its secret.
     */
    @Bean
    public FlywayMigrationStrategy checkThenMigrate(EncryptedColumns encryptedColumns, JwtUtil jwtUtil) {
        return flyway -> {
            encryptedColumns.requireKeyMatchesData(flyway.getConfiguration().getDataSource());
            flyway.migrate();
        };
    }
}
