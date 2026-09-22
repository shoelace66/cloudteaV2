-- Run using psql as the database administrator, AFTER the owner has logged in via WeChat.
-- psql "$DB_URL" -v owner_id='UUID copied from My Account' -v tenant_id='TENANT_UUID' -v store_id='STORE_UUID' -f deploy/bootstrap-owner.sql
-- Uses an existing registered account. Never inserts a fake OpenID or accepts a role from the client.
\set ON_ERROR_STOP on
BEGIN;
INSERT INTO staff_membership(tenant_id,store_id,user_id,role,status)
SELECT :'tenant_id'::uuid,:'store_id'::uuid,u.id,'OWNER','ACTIVE'
FROM platform_user u JOIN store s ON s.id=:'store_id'::uuid AND s.tenant_id=:'tenant_id'::uuid
WHERE u.id=:'owner_id'::uuid AND u.status='ACTIVE'
ON CONFLICT DO NOTHING;
SELECT m.user_id,m.role,m.status,s.name
FROM staff_membership m JOIN store s ON s.id=m.store_id
WHERE m.user_id=:'owner_id'::uuid AND m.tenant_id=:'tenant_id'::uuid AND m.store_id=:'store_id'::uuid;
COMMIT;
