package db.migration;

import org.flywaydb.core.api.migration.BaseJavaMigration;
import org.flywaydb.core.api.migration.Context;

import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.ResultSetMetaData;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Brings tables that Hibernate created before Flyway up to the V1 shape.
 * Adds missing columns and widens columns that are too small. Does nothing on a new database.
 * Java rather than SQL because MySQL has no "ADD COLUMN IF NOT EXISTS".
 */
public class V2__Upgrade_hibernate_created_schema extends BaseJavaMigration {

    private record Column(String table, String name, String type, int minimumSize) {
        Column(String table, String name, String type) {
            this(table, name, type, 0);
        }
    }

    /** Columns added to tables after their first release, or too small in older databases. */
    private static final List<Column> EXPECTED = List.of(
            new Column("users", "anti_phishing_phrase", "VARCHAR(255)"),
            new Column("users", "totp_secret", "VARCHAR(500)", 500),
            new Column("users", "totp_enabled", "BIT"),
            new Column("users", "webauthn_credential_id", "BLOB", 2048),
            new Column("users", "webauthn_public_key", "BLOB", 2048),
            new Column("users", "webauthn_sign_count", "BIGINT"),
            new Column("users", "kyc_verified", "BIT"),
            new Column("users", "account_number", "VARCHAR(500)", 500),
            new Column("users", "wallet_address", "VARCHAR(500)", 500));

    @Override
    public void migrate(Context context) throws Exception {
        Connection connection = context.getConnection();
        Map<String, Map<String, Integer>> tables = new HashMap<>();

        for (Column column : EXPECTED) {
            Map<String, Integer> existing = tables.get(column.table());
            if (existing == null) {
                existing = columnSizes(connection, column.table());
                tables.put(column.table(), existing);
            }

            Integer size = existing.get(column.name());
            if (size == null) {
                execute(connection, "ALTER TABLE " + column.table()
                        + " ADD COLUMN " + column.name() + " " + column.type());
            } else if (size < column.minimumSize()) {
                execute(connection, "ALTER TABLE " + column.table()
                        + " MODIFY COLUMN " + column.name() + " " + column.type());
            }
        }
    }

    /** Column name (lower case) to declared size. */
    private static Map<String, Integer> columnSizes(Connection connection, String table) throws SQLException {
        try (Statement statement = connection.createStatement();
             ResultSet rows = statement.executeQuery("SELECT * FROM " + table + " WHERE 1 = 0")) {
            ResultSetMetaData metaData = rows.getMetaData();
            Map<String, Integer> sizes = new HashMap<>();
            for (int i = 1; i <= metaData.getColumnCount(); i++) {
                sizes.put(metaData.getColumnName(i).toLowerCase(), metaData.getPrecision(i));
            }
            return sizes;
        }
    }

    private static void execute(Connection connection, String sql) throws SQLException {
        try (Statement statement = connection.createStatement()) {
            statement.execute(sql);
        }
    }
}
