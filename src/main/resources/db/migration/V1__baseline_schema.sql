-- Baseline schema. "IF NOT EXISTS" lets this run on a database that Hibernate created earlier;
-- V2 then adds whatever such a database is missing.
-- Works on MySQL 8 and on H2 in MySQL mode.

CREATE TABLE IF NOT EXISTS users (
    id                     BIGINT NOT NULL AUTO_INCREMENT,
    username               VARCHAR(255) NOT NULL,
    password               VARCHAR(255) NOT NULL,
    role                   VARCHAR(255),
    balance                DECIMAL(38,2),
    account_number         VARCHAR(500),
    kyc_verified           BIT,
    fiat_balance           FLOAT(53),
    crypto_balance         FLOAT(53),
    wallet_address         VARCHAR(500),
    anti_phishing_phrase   VARCHAR(255),
    totp_secret            VARCHAR(500),
    totp_enabled           BIT,
    webauthn_credential_id BLOB,
    webauthn_public_key    BLOB,
    webauthn_sign_count    BIGINT,
    PRIMARY KEY (id),
    CONSTRAINT uk_users_username UNIQUE (username)
);

CREATE TABLE IF NOT EXISTS transactions (
    id           BIGINT NOT NULL AUTO_INCREMENT,
    type         VARCHAR(255),
    amount       DECIMAL(19,4),
    timestamp    DATETIME(6),
    tx_hash      VARCHAR(255),
    user_id      BIGINT,
    currency     VARCHAR(255),
    fee          DECIMAL(19,4),
    status       VARCHAR(255),
    reference_id VARCHAR(255),
    PRIMARY KEY (id),
    CONSTRAINT uk_transactions_reference UNIQUE (reference_id),
    CONSTRAINT fk_transactions_user FOREIGN KEY (user_id) REFERENCES users (id)
);

CREATE TABLE IF NOT EXISTS scheduled_transactions (
    id                  BIGINT NOT NULL AUTO_INCREMENT,
    user_id             BIGINT NOT NULL,
    type                VARCHAR(255),
    currency            VARCHAR(255),
    amount              DECIMAL(19,4),
    target_address      VARCHAR(255),
    cron_expression     VARCHAR(255),
    next_execution_time DATETIME(6),
    active              BIT,
    PRIMARY KEY (id),
    CONSTRAINT fk_scheduled_transactions_user FOREIGN KEY (user_id) REFERENCES users (id)
);

CREATE TABLE IF NOT EXISTS beneficiaries (
    id             BIGINT NOT NULL AUTO_INCREMENT,
    name           VARCHAR(255) NOT NULL,
    account_number VARCHAR(255) NOT NULL,
    currency_type  VARCHAR(3),
    user_id        BIGINT NOT NULL,
    PRIMARY KEY (id),
    CONSTRAINT fk_beneficiaries_user FOREIGN KEY (user_id) REFERENCES users (id)
);

CREATE TABLE IF NOT EXISTS support_tickets (
    id          BIGINT NOT NULL AUTO_INCREMENT,
    subject     VARCHAR(255) NOT NULL,
    description VARCHAR(1000),
    status      VARCHAR(255),
    created_at  DATETIME(6),
    user_id     BIGINT,
    PRIMARY KEY (id),
    CONSTRAINT fk_support_tickets_user FOREIGN KEY (user_id) REFERENCES users (id)
);

CREATE TABLE IF NOT EXISTS audit_events (
    id         BIGINT NOT NULL AUTO_INCREMENT,
    username   VARCHAR(255) NOT NULL,
    action     VARCHAR(255) NOT NULL,
    detail     VARCHAR(255),
    ip_address VARCHAR(255) NOT NULL,
    outcome    VARCHAR(255) NOT NULL,
    timestamp  DATETIME(6) NOT NULL,
    PRIMARY KEY (id)
);
