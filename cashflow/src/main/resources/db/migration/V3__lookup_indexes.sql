-- Lookups that otherwise read the whole table, which slows down as people join.
create index memberships_user on memberships (user_id);
create index sessions_user on sessions (user_id);
create index otp_codes_created on otp_codes (created_at);
create index reminders_business on reminders (business_id, invoice_id);
