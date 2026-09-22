-- One confirmed business action per quote, even if the client changes its retry key.
CREATE UNIQUE INDEX uq_order_quote_once ON customer_order(quote_id) WHERE quote_id IS NOT NULL;

CREATE TABLE web_login_challenge (
    id uuid PRIMARY KEY,
    poll_token_hash varchar(64) NOT NULL UNIQUE,
    approval_code varchar(12) NOT NULL UNIQUE,
    user_id uuid REFERENCES platform_user(id),
    tenant_id uuid REFERENCES tenant(id),
    store_id uuid REFERENCES store(id),
    expires_at timestamptz NOT NULL,
    consumed_at timestamptz,
    created_at timestamptz NOT NULL DEFAULT now()
);
