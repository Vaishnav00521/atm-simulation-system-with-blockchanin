-- Data for a load test, for the throwaway copy only: 40,000 people, each with one business,
-- 5 buyers, 10 invoices, some payments and some history. Phone numbers are 70000 00001 upwards.
--   docker compose -p cf-load exec -T db psql -U cashflow -d cashflow -v ON_ERROR_STOP=1 < loadtest/seed.sql
\set people 40000

truncate users, otp_codes, sessions, businesses, memberships, buyers, invoices, payments, reminders,
         audit_events restart identity cascade;

insert into users (id, phone, name, created_at)
select n, '+91' || (7000000000 + n), 'Load ' || n, now() - interval '90 days'
from generate_series(1, :people) n;

insert into businesses (id, legal_name, udyam_number, udyam_category, activity, upi_id, created_at)
select n, 'Load Works ' || n, 'UDYAM-GJ-00-' || lpad(n::text, 7, '0'), 'MICRO', 'MANUFACTURING',
       'load' || n || '@upi', now() - interval '90 days'
from generate_series(1, :people) n;

insert into memberships (business_id, user_id, role, accepted)
select n, n, 'OWNER', true from generate_series(1, :people) n;

insert into buyers (id, business_id, name, phone, written_agreement, payment_days, created_at)
select (n - 1) * 5 + k, n, 'Buyer ' || k, '+919' || lpad(((n - 1) * 5 + k)::text, 9, '0'), true, 30,
       now() - interval '90 days'
from generate_series(1, :people) n, generate_series(1, 5) k;

insert into invoices (id, business_id, buyer_id, number, invoice_date, delivery_date, description,
                      subtotal, tax, total, udyam_category, activity, udyam_registered, written_agreement,
                      payment_days, due_date, reason, rule_version, pay_token, created_at)
select (n - 1) * 10 + k, n, (n - 1) * 5 + 1 + (k % 5), 'INV-' || k,
       current_date - 7 * k, current_date - 7 * k, 'Goods supplied',
       1000 * k, 180 * k, 1180 * k, 'MICRO', 'MANUFACTURING', true, true, 30,
       current_date - 7 * k + 30, 'LAW_AGREED', 'draft-2026-12',
       md5(((n - 1) * 10 + k)::text || random()::text), now() - interval '1 day' * (7 * k)
from generate_series(1, :people) n, generate_series(1, 10) k;

insert into payments (business_id, invoice_id, amount, received_on, method, idempotency_key, created_by,
                      created_at)
select n, (n - 1) * 10 + k, 500, current_date - 1, 'UPI', 'seed-' || n || '-' || k, n, now()
from generate_series(1, :people) n, generate_series(8, 10) k;

insert into audit_events (business_id, user_id, action, details, at)
select n, n, 'INVOICE_CREATED', 'seeded', now() - interval '1 hour' * k
from generate_series(1, :people) n, generate_series(1, 20) k;

select setval(pg_get_serial_sequence('users', 'id'), :people);
select setval(pg_get_serial_sequence('businesses', 'id'), :people);
select setval(pg_get_serial_sequence('buyers', 'id'), :people * 5);
select setval(pg_get_serial_sequence('invoices', 'id'), :people * 10);
analyze;
