package db.migration;

import org.flywaydb.core.api.migration.BaseJavaMigration;
import org.flywaydb.core.api.migration.Context;

import java.nio.charset.StandardCharsets;
import java.sql.*;
import java.time.LocalDateTime;

/**
 * Copies the single passkey stored on each user into webauthn_credentials. Existing
 * passkeys were bound to the username's bytes, so that stays their user handle.
 * Java rather than SQL because turning text into bytes differs between MySQL and H2.
 */
public class V7__Move_passkeys_into_their_own_table extends BaseJavaMigration {

    @Override
    public void migrate(Context context) throws Exception {
        Connection connection = context.getConnection();
        try (Statement select = connection.createStatement();
             ResultSet users = select.executeQuery("select id, username, webauthn_credential_id, "
                     + "webauthn_public_key, webauthn_sign_count from users "
                     + "where webauthn_credential_id is not null and webauthn_public_key is not null");
             PreparedStatement insert = connection.prepareStatement("insert into webauthn_credentials "
                     + "(user_id, credential_id, public_key, sign_count, label, created_at) values (?, ?, ?, ?, ?, ?)");
             PreparedStatement handle = connection.prepareStatement(
                     "update users set webauthn_user_handle = ? where id = ?")) {
            while (users.next()) {
                byte[] name = users.getString("username").getBytes(StandardCharsets.UTF_8);
                if (name.length > 64) {
                    continue; // longer than a user handle may be, so no authenticator accepted it
                }
                insert.setLong(1, users.getLong("id"));
                insert.setBytes(2, users.getBytes("webauthn_credential_id"));
                insert.setBytes(3, users.getBytes("webauthn_public_key"));
                insert.setLong(4, users.getLong("webauthn_sign_count"));
                insert.setString(5, "Passkey");
                insert.setTimestamp(6, Timestamp.valueOf(LocalDateTime.now()));
                insert.executeUpdate();
                handle.setBytes(1, name);
                handle.setLong(2, users.getLong("id"));
                handle.executeUpdate();
            }
        }
    }
}
