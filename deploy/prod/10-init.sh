#!/bin/sh
set -eu

# Official postgres entrypoint runs this only for a NEW volume. Secret values are read
# within psql, not passed as command-line arguments or echoed. Never enable shell tracing.
psql --username "$POSTGRES_USER" --dbname "$POSTGRES_DB" --set=ON_ERROR_STOP=1 <<'SQL'
\set runtime_password `cat /run/secrets/db_runtime_password`
\set migration_password `cat /run/secrets/db_migration_password`
CREATE ROLE nexacart LOGIN PASSWORD :'runtime_password';
CREATE ROLE nexacart_migrator LOGIN PASSWORD :'migration_password';
REVOKE ALL ON DATABASE nexacart FROM PUBLIC;
GRANT CONNECT ON DATABASE nexacart TO nexacart, nexacart_migrator;
ALTER SCHEMA public OWNER TO nexacart_migrator;
REVOKE CREATE ON SCHEMA public FROM PUBLIC;
GRANT USAGE ON SCHEMA public TO nexacart;
ALTER DEFAULT PRIVILEGES FOR ROLE nexacart_migrator IN SCHEMA public
    GRANT SELECT, INSERT, UPDATE, DELETE ON TABLES TO nexacart;
ALTER DEFAULT PRIVILEGES FOR ROLE nexacart_migrator IN SCHEMA public
    GRANT USAGE, SELECT ON SEQUENCES TO nexacart;
CREATE EXTENSION IF NOT EXISTS pg_trgm;
SQL
