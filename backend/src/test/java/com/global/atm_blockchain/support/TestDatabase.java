package com.global.atm_blockchain.support;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.env.EnvironmentPostProcessor;
import org.springframework.core.Ordered;
import org.springframework.core.env.ConfigurableEnvironment;
import org.springframework.core.env.MapPropertySource;
import org.testcontainers.containers.PostgreSQLContainer;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.Map;
import java.util.UUID;

/**
 * Gives every Spring context that asks for one (test.database=true) a new PostgreSQL database
 * on one shared container, with the two accounts of production: the owner for the migrations
 * and the low-privilege one the application runs as. So every test runs with its rights.
 */
public class TestDatabase implements EnvironmentPostProcessor, Ordered {

    public static final String OWNER = "atm_owner";
    public static final String APP = "atm_app";
    public static final String PASSWORD = UUID.randomUUID().toString();

    private static PostgreSQLContainer<?> server;

    @Override
    public void postProcessEnvironment(ConfigurableEnvironment environment, SpringApplication application) {
        if (!environment.getProperty("test.database", Boolean.class, false)) {
            return;
        }
        String url = newDatabase();
        environment.getPropertySources().addFirst(new MapPropertySource("test-database", Map.of(
                "spring.datasource.url", url,
                // A test of the startup checks may name another account
                "spring.datasource.username", environment.getProperty("test.database.app-user", APP),
                "spring.datasource.password", PASSWORD,
                "spring.flyway.user", OWNER,
                "spring.flyway.password", PASSWORD,
                // Several contexts are kept open at once
                "spring.datasource.hikari.minimum-idle", "0")));
    }

    /** @return the address of an empty database owned by atm_owner */
    public static synchronized String newDatabase() {
        if (server == null) {
            PostgreSQLContainer<?> container = new PostgreSQLContainer<>("postgres:17-alpine")
                    .withCommand("postgres", "-c", "max_connections=400", "-c", "fsync=off");
            container.start();
            execute(container, "create role " + OWNER + " login password '" + PASSWORD + "'",
                    "create role " + APP + " login password '" + PASSWORD + "'");
            server = container;
        }
        String name = "t_" + UUID.randomUUID().toString().replace("-", "");
        execute(server, "create database " + name + " owner " + OWNER);
        return "jdbc:postgresql://" + server.getHost() + ":" + server.getMappedPort(5432) + "/" + name;
    }

    private static void execute(PostgreSQLContainer<?> container, String... statements) {
        try (Connection connection = DriverManager.getConnection(
                container.getJdbcUrl(), container.getUsername(), container.getPassword());
             Statement statement = connection.createStatement()) {
            for (String sql : statements) {
                statement.execute(sql);
            }
        } catch (SQLException e) {
            throw new IllegalStateException("Could not prepare the test database", e);
        }
    }

    @Override
    public int getOrder() {
        return Ordered.LOWEST_PRECEDENCE; // after the settings files have been read
    }
}
