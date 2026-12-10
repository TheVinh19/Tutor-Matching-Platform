-- Database of the mock escrow partner (mock/payment-provider). Not a platform database: no platform service reads it.
-- Idempotent: runs on a fresh volume (docker-entrypoint-initdb.d) and can be re-run by hand on an existing one, see README.
\getenv partner_password PARTNER_DB_PASSWORD
SELECT format('CREATE ROLE partner_app LOGIN PASSWORD %L', :'partner_password')
WHERE NOT EXISTS (SELECT 1 FROM pg_roles WHERE rolname = 'partner_app') \gexec
SELECT 'CREATE DATABASE partner_db OWNER partner_app' WHERE NOT EXISTS (SELECT 1 FROM pg_database WHERE datname = 'partner_db') \gexec
REVOKE CONNECT ON DATABASE partner_db FROM PUBLIC;
GRANT CONNECT ON DATABASE partner_db TO partner_app;
