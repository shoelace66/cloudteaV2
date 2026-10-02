#!/bin/sh
set -eu

export PGDATA="${PGDATA:-/tmp/cloudtea-pgdata}"
export DB_URL="${DB_URL:-jdbc:postgresql://127.0.0.1:5432/cloudtea}"
export DB_USERNAME="${DB_USERNAME:-postgres}"
export DB_PASSWORD="${DB_PASSWORD:-}"

mkdir -p "$PGDATA" /app/data/uploads /app/data/marketing
chown -R postgres:postgres "$PGDATA" /app/data

if [ ! -s "$PGDATA/PG_VERSION" ]; then
  gosu postgres initdb -D "$PGDATA" --encoding=UTF8 --auth-local=trust --auth-host=trust >/dev/null
fi

gosu postgres pg_ctl -D "$PGDATA" -o "-c listen_addresses=127.0.0.1 -p 5432" -w start >/dev/null
if ! gosu postgres psql -d postgres -Atqc "SELECT 1 FROM pg_database WHERE datname='cloudtea'" | grep -q 1; then
  gosu postgres createdb cloudtea
fi
gosu postgres psql -d cloudtea -v ON_ERROR_STOP=1 -qc "CREATE EXTENSION IF NOT EXISTS vector; CREATE EXTENSION IF NOT EXISTS pgcrypto;"

socat TCP-LISTEN:8082,fork,reuseaddr TCP:127.0.0.1:8083 &
exec gosu postgres java -Djava.awt.headless=true -jar /app/app.jar --server.port=8083
