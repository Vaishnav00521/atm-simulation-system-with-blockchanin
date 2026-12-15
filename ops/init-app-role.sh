#!/bin/sh
# Runs once, when the database is first created: an ordinary account for the app, so that
# it never connects as the administrator.
set -eu
psql -v ON_ERROR_STOP=1 -U "$POSTGRES_USER" -d "$POSTGRES_DB" -v pw="$APP_DB_PASSWORD" <<'SQL'
create role cashflow_app login password :'pw';
alter schema public owner to cashflow_app;
SQL
