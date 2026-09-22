ALTER TABLE ai_run ADD COLUMN reserved_cost_yuan numeric(18,6) NOT NULL DEFAULT 0 CHECK (reserved_cost_yuan >= 0);

CREATE TABLE tenant_ai_quota (
    tenant_id uuid PRIMARY KEY REFERENCES tenant(id),
    monthly_limit_yuan numeric(18,6) NOT NULL CHECK (monthly_limit_yuan >= 0),
    reserved_cost_yuan numeric(18,6) NOT NULL DEFAULT 0 CHECK (reserved_cost_yuan >= 0),
    spent_cost_yuan numeric(18,6) NOT NULL DEFAULT 0 CHECK (spent_cost_yuan >= 0),
    period_start date NOT NULL,
    revision bigint NOT NULL DEFAULT 1,
    updated_at timestamptz NOT NULL DEFAULT now()
);

CREATE TABLE ai_usage (
    id uuid PRIMARY KEY,
    tenant_id uuid NOT NULL REFERENCES tenant(id),
    run_id uuid NOT NULL REFERENCES ai_run(id),
    provider varchar(40) NOT NULL,
    model varchar(100) NOT NULL,
    input_tokens integer CHECK (input_tokens >= 0),
    output_tokens integer CHECK (output_tokens >= 0),
    cost_yuan numeric(18,6),
    accounting_status varchar(20) NOT NULL CHECK (accounting_status IN ('KNOWN','UNKNOWN','NOT_BILLED')),
    created_at timestamptz NOT NULL DEFAULT now(),
    UNIQUE (run_id, provider, model)
);

INSERT INTO tenant_ai_quota(tenant_id,monthly_limit_yuan,period_start)
SELECT id,20.000000,date_trunc('month',current_date)::date FROM tenant;
