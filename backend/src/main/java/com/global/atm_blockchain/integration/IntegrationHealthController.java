package com.global.atm_blockchain.integration;

import com.global.atm_blockchain.config.properties.IntegrationProperties;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

import javax.sql.DataSource;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Open to anyone, so it says almost nothing: whether the database answers and whether the connection
 * is on, off or set up wrongly. No versions, no addresses, no names of settings.
 */
@RestController
public class IntegrationHealthController {

    private final JdbcTemplate jdbc;
    private final IntegrationProperties properties;

    public IntegrationHealthController(DataSource dataSource, IntegrationProperties properties) {
        this.jdbc = new JdbcTemplate(dataSource);
        this.properties = properties;
    }

    @GetMapping("/api/v1/health")
    public ResponseEntity<Map<String, String>> health() {
        boolean database;
        try {
            database = Integer.valueOf(1).equals(jdbc.queryForObject("select 1", Integer.class));
        } catch (RuntimeException down) {
            database = false;
        }
        Map<String, String> body = new LinkedHashMap<>();
        body.put("status", database ? "UP" : "DOWN");
        body.put("database", database ? "UP" : "DOWN");
        body.put("integration", !properties.enabled() ? "OFF" : properties.configured() ? "ON" : "MISCONFIGURED");
        return ResponseEntity.status(database ? 200 : 503).body(body);
    }
}
