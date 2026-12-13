-- Accounts and ledger. Works on MySQL 8 and on H2 in MySQL mode.

CREATE TABLE accounts (
    id       BIGINT         NOT NULL AUTO_INCREMENT,
    user_id  BIGINT         NOT NULL,
    currency VARCHAR(3)     NOT NULL,
    balance  DECIMAL(38,18) NOT NULL,
    version  BIGINT         NOT NULL,
    PRIMARY KEY (id),
    CONSTRAINT uk_accounts_user_currency UNIQUE (user_id, currency),
    CONSTRAINT fk_accounts_user FOREIGN KEY (user_id) REFERENCES users (id),
    CONSTRAINT ck_accounts_balance CHECK (balance >= 0)
);

-- Four decimal places cannot hold ETH amounts
ALTER TABLE transactions MODIFY COLUMN amount DECIMAL(38,18);
ALTER TABLE transactions MODIFY COLUMN fee DECIMAL(38,18);
ALTER TABLE scheduled_transactions MODIFY COLUMN amount DECIMAL(38,18);

ALTER TABLE transactions ADD COLUMN direction VARCHAR(3);
ALTER TABLE transactions ADD COLUMN counterparty VARCHAR(255);
ALTER TABLE transactions ADD COLUMN idempotency_key VARCHAR(120);
ALTER TABLE transactions ADD CONSTRAINT uk_transactions_idempotency UNIQUE (user_id, idempotency_key);
CREATE INDEX idx_transactions_user_time ON transactions (user_id, timestamp);

-- Append-only: the application never updates or deletes these rows
CREATE TABLE ledger_entries (
    id             BIGINT         NOT NULL AUTO_INCREMENT,
    account_id     BIGINT         NOT NULL,
    transaction_id BIGINT         NOT NULL,
    amount         DECIMAL(38,18) NOT NULL,
    balance_after  DECIMAL(38,18) NOT NULL,
    created_at     DATETIME(6)    NOT NULL,
    PRIMARY KEY (id),
    CONSTRAINT fk_ledger_account FOREIGN KEY (account_id) REFERENCES accounts (id),
    CONSTRAINT fk_ledger_transaction FOREIGN KEY (transaction_id) REFERENCES transactions (id)
);

-- What the users table held before its balance columns are dropped
CREATE TABLE legacy_user_balances (
    user_id        BIGINT NOT NULL,
    balance        DECIMAL(38,2),
    fiat_balance   FLOAT(53),
    crypto_balance FLOAT(53),
    PRIMARY KEY (user_id)
);
