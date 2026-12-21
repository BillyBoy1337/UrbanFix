#!/bin/sh
set -eu

create_database() {
    psql --set=ON_ERROR_STOP=1 --username "$POSTGRES_USER" --dbname "$POSTGRES_DB" \
        --set=service="$1" --set=service_password="$2" <<'SQL'
SELECT format('CREATE ROLE %I LOGIN PASSWORD %L', :'service', :'service_password') \gexec
SELECT format('CREATE DATABASE %I OWNER %I', :'service', :'service') \gexec
SELECT format('REVOKE CONNECT ON DATABASE %I FROM PUBLIC', :'service') \gexec
SQL
}

create_database identity "$IDENTITY_DB_PASSWORD"
create_database assets "$ASSETS_DB_PASSWORD"
create_database incidents "$INCIDENTS_DB_PASSWORD"
create_database photos "$PHOTOS_DB_PASSWORD"
