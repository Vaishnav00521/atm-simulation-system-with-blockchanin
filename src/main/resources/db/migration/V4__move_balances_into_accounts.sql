INSERT INTO legacy_user_balances (user_id, balance, fiat_balance, crypto_balance)
SELECT id, balance, fiat_balance, crypto_balance FROM users;

-- The old columns were floating point: round away the noise (cents for USD, 8 places for ETH).
-- The old "balance" column, from the removed server-rendered pages, is archived only.
INSERT INTO accounts (user_id, currency, balance, version)
SELECT id, 'USD', ROUND(GREATEST(COALESCE(fiat_balance, 0), 0), 2), 0 FROM users;

INSERT INTO accounts (user_id, currency, balance, version)
SELECT id, 'ETH', ROUND(GREATEST(COALESCE(crypto_balance, 0), 0), 8), 0 FROM users;

-- Describe rows written before these columns existed
UPDATE transactions SET currency = 'USD' WHERE currency IS NULL;
UPDATE transactions SET status = 'SUCCESS' WHERE status IS NULL;
UPDATE transactions SET direction = CASE WHEN UPPER(type) = 'DEPOSIT' THEN 'IN' ELSE 'OUT' END
WHERE direction IS NULL;

-- Each non-zero balance starts its ledger with one opening entry
INSERT INTO transactions (type, direction, currency, amount, fee, status, reference_id, user_id, timestamp)
SELECT 'OPENING', 'IN', currency, balance, 0, 'SUCCESS', CONCAT('OPEN-', id), user_id, CURRENT_TIMESTAMP(6)
FROM accounts WHERE balance > 0;

INSERT INTO ledger_entries (account_id, transaction_id, amount, balance_after, created_at)
SELECT a.id, t.id, a.balance, a.balance, t.timestamp
FROM accounts a JOIN transactions t ON t.reference_id = CONCAT('OPEN-', a.id);

-- The scheduled job never completed a run. Switch existing schedules off, so that
-- old ones (some created before amounts were validated) do not suddenly move money.
UPDATE scheduled_transactions SET active = FALSE;
