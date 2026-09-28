CREATE TABLE wechat_app_binding (
    app_id varchar(100) PRIMARY KEY,
    tenant_id uuid NOT NULL REFERENCES tenant(id),
    default_store_id uuid NOT NULL,
    status varchar(20) NOT NULL CHECK(status IN ('ACTIVE','DISABLED')),
    FOREIGN KEY(tenant_id,default_store_id) REFERENCES store(tenant_id,id)
);
CREATE TABLE wechat_identity (
    id uuid PRIMARY KEY,
    user_id uuid NOT NULL REFERENCES platform_user(id),
    app_id varchar(100) NOT NULL REFERENCES wechat_app_binding(app_id),
    open_id varchar(200) NOT NULL,
    union_id varchar(200),
    status varchar(20) NOT NULL CHECK(status IN ('ACTIVE','DISABLED')),
    created_at timestamptz NOT NULL DEFAULT now(),
    UNIQUE(app_id,open_id)
);
ALTER TABLE business_session ADD COLUMN app_id varchar(100);
ALTER TABLE business_session ADD COLUMN scope_version bigint NOT NULL DEFAULT 1 CHECK(scope_version>0);
-- Old ambiguous identifiers remain untouched; configured AppID is checked on first login.
