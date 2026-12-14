-- Creates the low-privilege account the application signs in as. Run once, as the database
-- owner, before the application's first start:
--   APP_DB_PASSWORD=... psql "<owner connection string>" -f backend/db/init/01-app-user.sql
-- Docker Compose runs it by itself when it creates the database. The tables and the rights on
-- them come from the migrations, which the owner runs.
\getenv app_password APP_DB_PASSWORD
create role atm_app login password :'app_password';
