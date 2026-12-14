-- Money leaves an account only with an approval made with a passkey or an authenticator code.
-- One row is one approval: for one user, one action, one amount and one recipient, spent once.

create table payment_approvals (
    id               uuid primary key,
    user_id          bigint         not null references users (id),
    action           varchar(32)    not null check (action in
                     ('WITHDRAW', 'TRANSFER', 'SCHEDULE_WITHDRAW', 'SCHEDULE_TRANSFER', 'CHANGE_SECURITY')),
    amount           numeric(19, 2) check (amount > 0),
    recipient        varchar(255),
    cron_expression  varchar(255),
    method           varchar(16)    not null check (method in ('PASSKEY', 'TOTP')),
    created_at       timestamptz(6) not null default now(),
    expires_at       timestamptz(6) not null,
    used_at          timestamptz(6),
    transaction_id   bigint references transactions (id),
    constraint approval_has_amount check (action = 'CHANGE_SECURITY' or amount is not null)
);
create index payment_approvals_user on payment_approvals (user_id, created_at);
create index payment_approvals_unused on payment_approvals (expires_at) where used_at is null;

-- The approval a standing order was created with. One without it cannot take money out.
alter table scheduled_transactions add column approval_id uuid references payment_approvals (id);

-- What was approved cannot be altered afterwards: only the fact of its use is written
grant select, insert, delete on payment_approvals to "${appUser}";
grant update (used_at, transaction_id) on payment_approvals to "${appUser}";
