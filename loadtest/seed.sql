-- 40,000 accounts load0000001.. with history, for load tests on a throwaway database.
-- Needs one account called loadtemplate, registered through the app with the password
-- in LoadTest.java; every seeded account gets the same password hash.
SET SESSION cte_max_recursion_depth = 1000000;

INSERT INTO users (username, password, role, kyc_verified, anti_phishing_phrase, totp_enabled)
WITH RECURSIVE n(i) AS (SELECT 1 UNION ALL SELECT i + 1 FROM n WHERE i < 40000)
SELECT CONCAT('load', LPAD(n.i, 7, '0')), t.password, 'USER', 1, 'Calm River 42', 0
FROM n, users t WHERE t.username = 'loadtemplate';

INSERT INTO accounts (user_id, currency, balance, version)
SELECT u.id, c.currency, c.balance, 0
FROM users u, (SELECT 'USD' AS currency, 15000 AS balance UNION ALL SELECT 'ETH', 2.5) c
WHERE u.username <> 'loadtemplate';

INSERT INTO transactions (user_id, currency, type, direction, amount, fee, status, reference_id, timestamp)
SELECT a.user_id, a.currency, 'OPENING', 'IN', a.balance, 0, 'SUCCESS', CONCAT('SEED-', a.id),
       NOW(6) - INTERVAL 90 DAY
FROM accounts a JOIN users u ON u.id = a.user_id WHERE u.username <> 'loadtemplate';

INSERT INTO ledger_entries (account_id, transaction_id, amount, balance_after, created_at)
SELECT a.id, t.id, a.balance, a.balance, t.timestamp
FROM accounts a JOIN transactions t ON t.reference_id = CONCAT('SEED-', a.id);

-- Twelve older entries each, outside the daily and weekly limits
INSERT INTO transactions (user_id, currency, type, direction, amount, fee, status, reference_id, timestamp)
WITH RECURSIVE n(i) AS (SELECT 1 UNION ALL SELECT i + 1 FROM n WHERE i < 12)
SELECT u.id, 'USD', 'WITHDRAW', 'OUT', 1, 0, 'SUCCESS', CONCAT('OLD-', u.id, '-', n.i),
       NOW(6) - INTERVAL (10 + n.i) DAY
FROM users u, n WHERE u.username <> 'loadtemplate';

-- Twenty activity records each
INSERT INTO audit_events (username, action, detail, ip_address, outcome, timestamp)
WITH RECURSIVE n(i) AS (SELECT 1 UNION ALL SELECT i + 1 FROM n WHERE i < 20)
SELECT u.username, 'LOGIN', 'Password', '198.18.0.1', 'SUCCESS', NOW(6) - INTERVAL n.i DAY
FROM users u, n WHERE u.username <> 'loadtemplate';

ANALYZE TABLE users, accounts, transactions, ledger_entries, audit_events;
