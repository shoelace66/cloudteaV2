ALTER TABLE customer_agent_action DROP CONSTRAINT customer_agent_action_type_check;
ALTER TABLE customer_agent_action ADD CONSTRAINT customer_agent_action_type_check
    CHECK(type IN ('NAVIGATE','ORDER_PREFILL','CREATE_TICKET','REQUEST_HANDOFF','CART_ADD','ADDRESS_SAVE','PROFILE_UPDATE'));
