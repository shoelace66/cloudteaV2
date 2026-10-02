-- Repair pre-fix orders without replaying payments, stock movements or points awards.
UPDATE customer_order
SET fulfillment_status='CANCELLED', revision=revision+1, updated_at=now()
WHERE payment_status='REFUNDED' AND fulfillment_status<>'CANCELLED';

UPDATE owned_tea tea
SET status='ARCHIVED', remaining_grams=0, revision=tea.revision+1
FROM order_item item
JOIN customer_order orders ON orders.id=item.order_id AND orders.tenant_id=item.tenant_id
WHERE tea.order_item_id=item.id AND tea.tenant_id=item.tenant_id
  AND tea.customer_id=orders.customer_id AND tea.store_id=orders.store_id
  AND orders.payment_status='REFUNDED'
  AND (tea.status<>'ARCHIVED' OR tea.remaining_grams IS DISTINCT FROM 0);

UPDATE brew_plan plan
SET status='SUPERSEDED'
FROM owned_tea tea
JOIN order_item item ON item.id=tea.order_item_id AND item.tenant_id=tea.tenant_id
JOIN customer_order orders ON orders.id=item.order_id AND orders.tenant_id=item.tenant_id
WHERE plan.owned_tea_id=tea.id AND plan.tenant_id=tea.tenant_id
  AND tea.customer_id=orders.customer_id AND tea.store_id=orders.store_id
  AND orders.payment_status='REFUNDED' AND plan.status='ACTIVE';

UPDATE brew_session session
SET status='CANCELLED', ended_at=now()
FROM owned_tea tea
JOIN order_item item ON item.id=tea.order_item_id AND item.tenant_id=tea.tenant_id
JOIN customer_order orders ON orders.id=item.order_id AND orders.tenant_id=item.tenant_id
WHERE session.owned_tea_id=tea.id AND session.tenant_id=tea.tenant_id
  AND tea.customer_id=orders.customer_id AND tea.store_id=orders.store_id
  AND orders.payment_status='REFUNDED' AND session.status='RUNNING';

-- Legacy manual cashier confirmations omitted coupon consumption. Recover the
-- recorded payment timestamp when present; otherwise use the order's update time.
UPDATE customer_coupon coupon
SET status='USED', used_at=coalesce(coupon.used_at,
    (SELECT min(payment.verified_at) FROM payment_record payment
     WHERE payment.tenant_id=orders.tenant_id AND payment.order_id=orders.id
       AND payment.status='CONFIRMED'), orders.updated_at)
FROM customer_order orders
WHERE coupon.order_id=orders.id AND coupon.tenant_id=orders.tenant_id
  AND coupon.store_id=orders.store_id AND coupon.customer_id=orders.customer_id
  AND orders.coupon_id=coupon.id AND coupon.status='LOCKED'
  AND orders.payment_status IN ('PAID','EXTERNAL_CONFIRMED','REFUNDING','REFUNDED');

-- Use the same full-refund eligibility as RefundController; expired/ended
-- campaigns stay consumed and cannot become spendable again.
UPDATE customer_coupon coupon
SET status='AVAILABLE', order_id=NULL, used_at=NULL
FROM customer_order orders, coupon_campaign campaign
WHERE coupon.order_id=orders.id AND coupon.tenant_id=orders.tenant_id
  AND coupon.store_id=orders.store_id AND coupon.customer_id=orders.customer_id
  AND orders.coupon_id=coupon.id AND orders.payment_status='REFUNDED'
  AND coupon.campaign_id=campaign.id AND campaign.tenant_id=coupon.tenant_id
  AND campaign.store_id=coupon.store_id AND campaign.status='ACTIVE'
  AND campaign.ends_at>now() AND coupon.status='USED';
