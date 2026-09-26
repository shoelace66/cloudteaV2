-- Platform administration is deliberately separate from tenant staff identities.
CREATE TABLE admin_account (
    id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    username varchar(64) NOT NULL UNIQUE,
    password_hash varchar(100) NOT NULL,
    display_name varchar(80) NOT NULL,
    status varchar(20) NOT NULL DEFAULT 'ACTIVE' CHECK (status IN ('ACTIVE','DISABLED')),
    failed_attempts integer NOT NULL DEFAULT 0,
    locked_until timestamptz,
    created_at timestamptz NOT NULL DEFAULT now()
);
CREATE TABLE admin_session (
    id uuid PRIMARY KEY,
    admin_id uuid NOT NULL REFERENCES admin_account(id),
    token_hash char(64) NOT NULL UNIQUE,
    expires_at timestamptz NOT NULL,
    revoked_at timestamptz,
    created_at timestamptz NOT NULL DEFAULT now()
);
CREATE INDEX ix_admin_session_expiry ON admin_session(expires_at);
CREATE TABLE merchant_credential (
    user_id uuid PRIMARY KEY REFERENCES platform_user(id),
    username varchar(64) NOT NULL UNIQUE,
    password_hash varchar(100) NOT NULL,
    failed_attempts integer NOT NULL DEFAULT 0,
    locked_until timestamptz,
    updated_at timestamptz NOT NULL DEFAULT now()
);
