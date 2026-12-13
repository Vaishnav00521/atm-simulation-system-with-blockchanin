-- On-chain payments waiting to be made (an outbox) and their outcome.

CREATE TABLE chain_transfers (
    id                   BIGINT         NOT NULL AUTO_INCREMENT,
    transaction_id       BIGINT         NOT NULL,
    user_id              BIGINT         NOT NULL,
    to_address           VARCHAR(42)    NOT NULL,
    amount               DECIMAL(38,18) NOT NULL,
    reference            VARCHAR(66)    NOT NULL,
    chain_id             BIGINT         NOT NULL,
    contract_address     VARCHAR(42)    NOT NULL,
    status               VARCHAR(12)    NOT NULL,
    nonce                BIGINT,
    gas_limit            BIGINT,
    max_fee_per_gas      BIGINT,
    max_priority_fee     BIGINT,
    raw_transaction      VARCHAR(2000),
    tx_hash              VARCHAR(66),
    replaced_hashes      VARCHAR(1400),
    block_number         BIGINT,
    attempts             INT            NOT NULL,
    last_error           VARCHAR(500),
    created_at           DATETIME(6)    NOT NULL,
    broadcast_at         DATETIME(6),
    submitted_at         DATETIME(6),
    completed_at         DATETIME(6),
    next_attempt_at      DATETIME(6)    NOT NULL,
    PRIMARY KEY (id),
    CONSTRAINT uk_chain_transaction UNIQUE (transaction_id),
    CONSTRAINT uk_chain_reference UNIQUE (reference),
    CONSTRAINT fk_chain_transaction FOREIGN KEY (transaction_id) REFERENCES transactions (id),
    CONSTRAINT fk_chain_user FOREIGN KEY (user_id) REFERENCES users (id)
);
CREATE INDEX idx_chain_status ON chain_transfers (status, next_attempt_at);
CREATE INDEX idx_chain_user ON chain_transfers (user_id);

-- One row, locked while a nonce is chosen so that two instances cannot pick the same one
CREATE TABLE chain_locks (
    name VARCHAR(20) NOT NULL,
    PRIMARY KEY (name)
);
INSERT INTO chain_locks (name) VALUES ('nonce');
