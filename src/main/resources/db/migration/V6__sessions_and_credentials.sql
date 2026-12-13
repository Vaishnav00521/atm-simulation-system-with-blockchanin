-- Sessions, passkeys and two-factor recovery codes. Works on MySQL 8 and on H2 in MySQL mode.

CREATE TABLE sessions (
    id            VARCHAR(36)  NOT NULL,
    user_id       BIGINT       NOT NULL,
    token_hash    VARCHAR(64)  NOT NULL,
    previous_hash VARCHAR(64),
    rotated_at    DATETIME(6),
    created_at    DATETIME(6)  NOT NULL,
    last_used_at  DATETIME(6)  NOT NULL,
    expires_at    DATETIME(6)  NOT NULL,
    revoked_at    DATETIME(6),
    ip_address    VARCHAR(64),
    user_agent    VARCHAR(255),
    PRIMARY KEY (id),
    CONSTRAINT fk_sessions_user FOREIGN KEY (user_id) REFERENCES users (id)
);
CREATE INDEX idx_sessions_user ON sessions (user_id);
CREATE INDEX idx_sessions_expiry ON sessions (expires_at);

CREATE TABLE webauthn_credentials (
    id            BIGINT          NOT NULL AUTO_INCREMENT,
    user_id       BIGINT          NOT NULL,
    credential_id VARBINARY(1023) NOT NULL,
    public_key    VARBINARY(2048) NOT NULL,
    sign_count    BIGINT          NOT NULL,
    label         VARCHAR(100)    NOT NULL,
    created_at    DATETIME(6)     NOT NULL,
    last_used_at  DATETIME(6),
    PRIMARY KEY (id),
    CONSTRAINT uk_webauthn_credential UNIQUE (credential_id),
    CONSTRAINT fk_webauthn_user FOREIGN KEY (user_id) REFERENCES users (id)
);
CREATE INDEX idx_webauthn_user ON webauthn_credentials (user_id);

CREATE TABLE totp_recovery_codes (
    id        BIGINT      NOT NULL AUTO_INCREMENT,
    user_id   BIGINT      NOT NULL,
    code_hash VARCHAR(64) NOT NULL,
    used_at   DATETIME(6),
    PRIMARY KEY (id),
    CONSTRAINT uk_recovery_code UNIQUE (user_id, code_hash),
    CONSTRAINT fk_recovery_user FOREIGN KEY (user_id) REFERENCES users (id)
);

-- The random identifier a passkey is bound to (never the username for new ones)
ALTER TABLE users ADD COLUMN webauthn_user_handle VARBINARY(64);
ALTER TABLE users ADD CONSTRAINT uk_users_webauthn_handle UNIQUE (webauthn_user_handle);
-- The last accepted authenticator time step, so that a code cannot be used twice
ALTER TABLE users ADD COLUMN totp_last_step BIGINT;
