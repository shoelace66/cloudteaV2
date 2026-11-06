"""Merchant UI regression tests. All /api calls are intercepted: no real data/model calls.

Start merchant Vite on 127.0.0.1:5183, then run this file with Python Playwright.
MERCHANT_TEST_CHANNEL=msedge can reuse installed Edge instead of bundled Chromium.
"""
import copy
import json
import os
from pathlib import Path
import unittest
from urllib.parse import urlparse

from playwright.sync_api import sync_playwright, expect


class MerchantBrowserTests(unittest.TestCase):
    @classmethod
    def setUpClass(cls):
        cls.playwright = sync_playwright().start()
        cls.browser = cls.playwright.chromium.launch(
            headless=True, channel=os.environ.get("MERCHANT_TEST_CHANNEL") or None)

    @classmethod
    def tearDownClass(cls):
        cls.browser.close()
        cls.playwright.stop()

    def setUp(self):
        self.context = self.browser.new_context(viewport={"width": 1440, "height": 1000})
        self.page = self.context.new_page()
        self.page.set_default_timeout(3000)
        self.errors = []
        self.page.on("pageerror", lambda error: self.errors.append(str(error)))
        self.role = "OWNER"
        self.held_orders = []
        self.hold_orders = False
        self.writes = []
        self.reads = []
        self.campaigns = []
        self.reject_type = False
        self.hold_write_path = None
        self.held_writes = []
        self.catalog = [{"product_id": "p1", "product_name": "测试红茶", "product_type": "TEA",
                         "tea_type": "红茶", "product_status": "PUBLISHED", "product_revision": 1,
                         "sku_id": "s1", "sku_name": "红茶100克", "price_fen": 12800,
                         "on_hand": 10, "reserved": 0, "available": 10, "stock_revision": 1}]
        self.order = {"id": "o1", "order_no": "CT-ORDER-1", "created_at": "2026-10-02T00:00:00Z",
                      "total_fen": 25600, "discount_fen": 0, "payment_status": "EXTERNAL_CONFIRMED",
                      "payment_mode": "EXTERNAL_CASHIER", "delivery_mode": "EXPRESS", "fulfillment_status": "READY",
                      "items": [{"name": "红茶100克", "quantity": 2, "unitPriceFen": 12800}],
                      "address_snapshot": json.dumps({"recipient": "测试收件人", "phone": "13800000000",
                         "province": "福建省", "city": "福州市", "district": "测试区", "detail": "测试路88号"})}
        self.refunds = [{"id": "r1", "order_id": "o1", "order_no": "CT-ORDER-1", "amount_fen": 12800,
                         "reason": "测试退款", "status": "PROCESSING", "payment_mode": "EXTERNAL_CASHIER",
                         "fulfillment_status": "SHIPPED"}]
        self.context.route("**/api/**", self.route)

    def tearDown(self):
        self.context.close()
        self.assertEqual(self.errors, [], "Unexpected JavaScript errors")

    @staticmethod
    def fulfill(route, body, status=200):
        route.fulfill(status=status, content_type="application/json", body=json.dumps(body, ensure_ascii=False))

    def route(self, route):
        request = route.request
        path = urlparse(request.url).path
        if request.method != "GET":
            body = request.post_data_json if request.post_data else None
            self.writes.append((path, body))
            if path == self.hold_write_path:
                self.held_writes.append(route)
                return
            if path.endswith("/type") and self.reject_type:
                return self.fulfill(route, {"error": {"code": "REVISION_CONFLICT", "message": "商品已变化，请刷新后重试"}}, 409)
            if path.endswith("/type"):
                for row in self.catalog:
                    row["product_type"] = body["productType"]
                    row["product_revision"] += 1
            if path.endswith("/withdraw"):
                for row in self.catalog:
                    row["product_status"] = "WITHDRAWN"
            if request.method == "DELETE" and path.startswith("/api/v1/merchant/catalog/"):
                product_id = path.rsplit("/", 1)[1]
                self.catalog = [row for row in self.catalog if row["product_id"] != product_id]
            if path == "/api/v1/merchant/campaigns":
                self.campaigns.append({"id": "campaign-1", "name": body["name"],
                                       "content_draft": body["content"], "status": "DRAFT", "revision": 1,
                                       "tasting_event_id": body.get("tastingEventId"), "tasting_event_title": "测试品鉴"})
            elif path.startswith("/api/v1/merchant/campaigns/"):
                if path.endswith("/tasting-event"):
                    self.campaigns[0].update({"tasting_event_id": body["tastingEventId"], "tasting_event_title": "测试品鉴", "revision": body["revision"]+1})
                else:
                    self.campaigns[0]["status"] = {"approve": "APPROVED", "activate": "ACTIVE", "end": "ENDED"}[path.rsplit("/", 1)[1]]
            return self.fulfill(route, {})
        self.reads.append(path)
        if path == "/api/v1/orders/merchant" and self.hold_orders:
            self.held_orders.append(route)
            return
        values = {
            "/api/v1/public/runtime": {"demoMode": True},
            "/api/v1/auth/me": {"roles": [self.role], "demoMode": True},
            "/api/v1/merchant/dashboard": {"asOf": "2026-10-02T00:00:00Z", "values": {
                "published_products": 1, "low_stock_skus": 0, "upcoming_bookings": 0, "open_tickets": 0}},
            "/api/v1/merchant/settings": {"name": "测试门店", "address": "测试地址", "settings": {}},
            "/api/v1/merchant/metrics/funnel": {"values": {"paid_orders": 3, "verified_revenue_fen": 0}},
            "/api/v1/merchant/catalog": self.catalog,
            "/api/v1/merchant/campaigns": self.campaigns,
            "/api/v1/orders/merchant": [self.order],
            "/api/v1/refunds/merchant": self.refunds,
            "/api/v1/merchant/knowledge": [{"id": "k1", "title": "红茶冲泡知识", "status": "READY", "version_id": "v1"}],
            "/api/v1/merchant/contest-metrics": {},
            "/api/v1/merchant/metrics/stock-alerts": {"values": []},
            "/api/v1/merchant/tasting-events": [{"id": "t1", "title": "测试品鉴", "status": "PUBLISHED", "starts_at": "2099-11-04T09:00:00Z"}],
        }
        self.fulfill(route, copy.deepcopy(values.get(path, [])))

    def open(self):
        self.page.goto(os.environ.get("MERCHANT_TEST_URL", "http://127.0.0.1:5183"))
        self.page.wait_for_load_state("networkidle")
        # The compact layout intentionally hides the store card on small screens.
        expect(self.page.get_by_text("测试门店", exact=True)).to_have_count(1)

    def nav(self, name):
        self.page.get_by_role("navigation", name="工作台导航").get_by_role("button", name=name).click()

    def test_late_orders_cannot_overwrite_catalog(self):
        self.open()
        self.hold_orders = True
        self.nav("订单管理")
        self.page.wait_for_timeout(100)
        self.assertEqual(len(self.held_orders), 1)
        self.nav("商品管理")
        expect(self.page.get_by_role("heading", name="测试红茶", exact=True)).to_be_visible()
        self.fulfill(self.held_orders.pop(), [self.order])
        self.page.wait_for_timeout(150)
        expect(self.page.get_by_role("heading", name="测试红茶", exact=True)).to_be_visible()

    def test_late_error_cannot_leak_into_another_page(self):
        self.open()
        self.hold_orders = True
        self.nav("订单管理")
        self.page.wait_for_timeout(100)
        self.nav("商品管理")
        expect(self.page.get_by_role("heading", name="测试红茶", exact=True)).to_be_visible()
        self.fulfill(self.held_orders.pop(), {"error": {"message": "旧订单请求失败"}}, 500)
        self.page.wait_for_timeout(150)
        expect(self.page.get_by_role("alert")).to_have_count(0)

    def test_order_details_and_payment_label(self):
        self.open()
        self.nav("订单管理")
        expect(self.page.get_by_text("测试收件人", exact=False)).to_be_visible()
        expect(self.page.get_by_text("测试路88号", exact=False)).to_be_visible()
        expect(self.page.get_by_text("红茶100克", exact=False)).to_be_visible()
        expect(self.page.get_by_text("外部收款已登记", exact=False)).to_be_visible()
        expect(self.page.get_by_text("模拟支付成功", exact=False)).to_have_count(0)
        if os.environ.get("MERCHANT_TEST_ARTIFACTS"):
            output = Path(os.environ["MERCHANT_TEST_ARTIFACTS"])
            output.mkdir(parents=True, exist_ok=True)
            self.page.screenshot(path=str(output / "merchant-order-details.png"), full_page=True)

    def test_refund_preserves_actual_reference(self):
        self.open()
        self.nav("订单管理")
        self.page.once("dialog", lambda dialog: dialog.accept("REAL-REFUND-20261002"))
        self.page.get_by_role("button", name="确认已退款", exact=True).click()
        self.page.wait_for_load_state("networkidle")
        payload = next(body for path, body in self.writes if path.endswith("/complete"))
        self.assertEqual(payload["channelReference"], "REAL-REFUND-20261002")

    def test_return_can_be_received_without_restocking(self):
        self.refunds[0]["status"] = "REQUESTED"
        self.open()
        self.nav("订单管理")
        self.page.once("dialog", lambda dialog: dialog.accept())
        self.page.get_by_role("button", name="退货收件（不回库）", exact=True).click()
        self.page.wait_for_load_state("networkidle")
        payload = next(body for path, body in self.writes if path.endswith("/return-received"))
        self.assertFalse(payload["restock"])

    def test_staff_cannot_see_owner_only_controls(self):
        self.role = "STAFF"
        self.catalog[0]["product_status"] = "DRAFT"
        self.open()
        self.nav("商品管理")
        expect(self.page.get_by_role("heading", name="商品与实时库存")).to_be_visible()
        expect(self.page.get_by_role("button", name="审核并发布", exact=True)).to_have_count(0)
        expect(self.page.get_by_role("button", name="删除商品", exact=True)).to_have_count(0)
        expect(self.page.get_by_role("combobox", name="测试红茶商品类型")).to_have_count(0)
        self.nav("营销活动管理")
        expect(self.page.get_by_role("heading", name="优惠券与积分兑换")).to_be_visible()
        expect(self.page.get_by_role("button", name="创建优惠券", exact=True)).to_have_count(0)
        expect(self.page.get_by_role("button", name="创建折扣", exact=True)).to_have_count(0)
        self.page.get_by_role("button", name="预约与品鉴", exact=True).click()
        expect(self.page.get_by_role("heading", name="活动名额与到场")).to_be_visible()
        expect(self.page.get_by_role("button", name="审核发布", exact=True)).to_have_count(0)
        expect(self.page.get_by_role("button", name="取消活动", exact=True)).to_have_count(0)

    def test_product_delete_requires_confirmation_and_refreshes_catalog(self):
        self.open()
        self.nav("商品管理")
        self.page.once("dialog", lambda dialog: dialog.dismiss())
        self.page.get_by_role("button", name="删除商品", exact=True).click()
        self.assertFalse(any(path == "/api/v1/merchant/catalog/p1" for path, _ in self.writes))
        expect(self.page.get_by_role("heading", name="测试红茶", exact=True)).to_be_visible()
        self.page.once("dialog", lambda dialog: dialog.accept())
        self.page.get_by_role("button", name="删除商品", exact=True).click()
        expect(self.page.get_by_role("heading", name="测试红茶", exact=True)).to_have_count(0)
        expect(self.page.get_by_text("商品已删除", exact=True)).to_be_visible()
        self.assertEqual(sum(path == "/api/v1/merchant/catalog/p1" for path, _ in self.writes), 1)

    def test_marketing_deduplicates_product_options(self):
        self.catalog.append({**self.catalog[0], "sku_id": "s2", "sku_name": "红茶200克"})
        self.open()
        self.nav("营销活动管理")
        expect(self.page.get_by_role("combobox", name="在售商品").locator("option[value=p1]")).to_have_count(1)

    def test_campaign_lifecycle_runs_from_marketing_not_settings(self):
        self.open()
        self.nav("账号管理中心")
        expect(self.page.get_by_role("heading", name="门店设置", exact=True)).to_be_visible()
        expect(self.page.get_by_role("button", name="保存活动草稿", exact=True)).to_have_count(0)
        expect(self.page.get_by_text("建立可停止的实验", exact=True)).to_have_count(0)
        self.assertFalse(any("/campaigns" in path or "/experiments" in path for path in self.reads))

        self.nav("营销活动管理")
        panel = self.page.locator("section.panel").filter(has=self.page.get_by_role("heading", name="推广活动", exact=True))
        panel.get_by_label("活动名称", exact=True).fill("秋季红茶上新")
        panel.get_by_label("草稿内容", exact=True).fill("介绍新茶特点、适合人群和活动安排")
        panel.get_by_label("关联报名品鉴会", exact=True).select_option("t1")
        panel.get_by_role("button", name="保存活动草稿", exact=True).click()
        expect(panel.get_by_text("秋季红茶上新 · 草稿", exact=True)).to_be_visible()
        panel.get_by_role("button", name="审核", exact=True).click()
        expect(panel.get_by_text("秋季红茶上新 · 已审核", exact=True)).to_be_visible()
        panel.get_by_role("button", name="启用并开放展示", exact=True).click()
        expect(panel.get_by_text("秋季红茶上新 · 进行中", exact=True)).to_be_visible()
        panel.get_by_role("button", name="结束", exact=True).click()
        expect(panel.get_by_text("秋季红茶上新 · 已结束", exact=True)).to_be_visible()
        self.assertEqual([path for path, _ in self.writes], [
            "/api/v1/merchant/campaigns", "/api/v1/merchant/campaigns/campaign-1/approve",
            "/api/v1/merchant/campaigns/campaign-1/activate", "/api/v1/merchant/campaigns/campaign-1/end"])
        self.assertFalse(any("/experiments" in path for path in self.reads))
        expect(self.page.get_by_role("button", name="保存实验草稿", exact=True)).to_have_count(0)
        if os.environ.get("MERCHANT_TEST_ARTIFACTS"):
            output = Path(os.environ["MERCHANT_TEST_ARTIFACTS"])
            output.mkdir(parents=True, exist_ok=True)
            panel.screenshot(path=str(output / "marketing-campaigns.png"))

    def test_staff_can_save_campaign_draft_but_cannot_publish(self):
        self.role = "STAFF"
        self.campaigns = [{"id": "existing", "name": "已有活动", "status": "ACTIVE"}]
        self.open()
        self.nav("营销活动管理")
        panel = self.page.locator("section.panel").filter(has=self.page.get_by_role("heading", name="推广活动", exact=True))
        expect(panel.get_by_text("已有活动 · 进行中", exact=True)).to_be_visible()
        panel.get_by_label("活动名称", exact=True).fill("店员草稿")
        panel.get_by_label("草稿内容", exact=True).fill("等待店主审核的活动内容")
        panel.get_by_label("关联报名品鉴会", exact=True).select_option("t1")
        panel.get_by_role("button", name="保存活动草稿", exact=True).click()
        expect(panel.get_by_text("店员草稿 · 草稿", exact=True)).to_be_visible()
        for name in ("审核", "启用并开放展示", "保存关联", "结束"):
            expect(panel.get_by_role("button", name=name, exact=True)).to_have_count(0)
        self.assertEqual(len(self.writes), 1)

    def test_existing_active_campaign_can_link_the_original_booking_event(self):
        self.campaigns = [{"id": "old", "name": "茶礼搭配活动", "status": "ACTIVE", "revision": 3}]
        self.open()
        self.nav("营销活动管理")
        panel = self.page.locator("section.panel").filter(has=self.page.get_by_role("heading", name="推广活动", exact=True))
        expect(panel.get_by_text("未关联报名品鉴会，用户端不会显示为可报名活动。", exact=True)).to_be_visible()
        panel.get_by_label("茶礼搭配活动关联报名品鉴会", exact=True).select_option("t1")
        panel.get_by_role("button", name="保存关联", exact=True).click()
        expect(panel.get_by_text("报名品鉴会：测试品鉴", exact=True)).to_be_visible()
        expect(panel.get_by_role("button", name="保存关联", exact=True)).to_have_count(0)
        self.assertEqual(self.writes, [("/api/v1/merchant/campaigns/old/tasting-event", {"tastingEventId": "t1", "revision": 3})])
        if os.environ.get("MERCHANT_TEST_ARTIFACTS"):
            self.page.screenshot(path=str(Path(os.environ["MERCHANT_TEST_ARTIFACTS"]) / "campaign-linked-desktop.png"), full_page=True)
        self.page.set_viewport_size({"width": 390, "height": 844})
        self.assertLessEqual(self.page.evaluate("document.documentElement.scrollWidth"), 390)

    def test_unlinked_approved_campaign_cannot_claim_it_is_ready_for_user_registration(self):
        self.campaigns = [{"id": "old", "name": "未关联推广", "status": "APPROVED", "revision": 2}]
        self.open()
        self.nav("营销活动管理")
        expect(self.page.get_by_role("button", name="启用并开放展示", exact=True)).to_be_disabled()
        self.assertEqual(self.writes, [])

    def test_product_type_failure_restores_persisted_value(self):
        self.reject_type = True
        self.open()
        self.nav("商品管理")
        selector = self.page.locator("section.panel").filter(has=self.page.get_by_role("heading", name="商品类型")).get_by_role("combobox")
        selector.select_option("GIFT")
        expect(self.page.get_by_role("alert")).to_contain_text("商品已变化")
        expect(selector).to_have_value("TEA")

    def test_owner_can_withdraw_published_product(self):
        self.open()
        self.nav("商品管理")
        self.page.once("dialog", lambda dialog: dialog.accept())
        self.page.get_by_role("button", name="下架商品", exact=True).click()
        expect(self.page.get_by_text("已撤回", exact=True)).to_be_visible()
        self.assertTrue(any(path.endswith("/withdraw") for path, _ in self.writes))

    def test_knowledge_ready_is_not_shipping(self):
        self.open()
        self.nav("茶品知识库运维")
        expect(self.page.get_by_text("已审核待发布", exact=False)).to_be_visible()
        expect(self.page.get_by_text("待发货", exact=False)).to_have_count(0)

    def test_subnav_title_and_mixed_payment_metric(self):
        self.open()
        expect(self.page.get_by_text("已付款订单（含演示）", exact=True)).to_be_visible()
        self.page.get_by_role("button", name="库存盘点", exact=True).click()
        expect(self.page.get_by_role("heading", name="库存盘点", exact=True)).to_be_visible()

    def test_demo_payment_keeps_its_simulation_label(self):
        self.order["payment_mode"] = "DEMO"
        self.open()
        self.nav("订单管理")
        expect(self.page.get_by_text("模拟支付成功", exact=False)).to_be_visible()
        expect(self.page.get_by_text("外部收款已登记", exact=False)).to_have_count(0)

    def test_malformed_address_does_not_crash_orders(self):
        self.order["address_snapshot"] = "{invalid-json"
        self.open()
        self.nav("订单管理")
        expect(self.page.get_by_text("收货地址缺失或无法读取", exact=False)).to_be_visible()
        expect(self.page.get_by_role("button", name="确认已退款", exact=True)).to_be_visible()

    def test_cancel_withdraw_never_sends_a_request(self):
        self.open()
        self.nav("商品管理")
        self.page.once("dialog", lambda dialog: dialog.dismiss())
        self.page.get_by_role("button", name="下架商品", exact=True).click()
        self.assertEqual(self.writes, [])
        expect(self.page.get_by_text("已发布", exact=True)).to_be_visible()

    def test_late_write_does_not_reset_the_current_page(self):
        self.hold_write_path = "/api/v1/merchant/catalog/p1/withdraw"
        self.open()
        self.nav("商品管理")
        self.page.once("dialog", lambda dialog: dialog.accept())
        self.page.get_by_role("button", name="下架商品", exact=True).click()
        self.nav("用户会员管理")
        expect(self.page.get_by_role("heading", name="本门店用户会员")).to_be_visible()
        self.fulfill(self.held_writes.pop(), {})
        self.page.wait_for_load_state("networkidle")
        expect(self.page.get_by_role("heading", name="本门店用户会员")).to_be_visible()
        expect(self.page.get_by_text("商品已下架", exact=True)).to_have_count(0)

    def test_old_refund_outside_latest_orders_remains_actionable(self):
        self.refunds[0].update(status="REQUESTED", order_id="older-than-latest-100")
        self.open()
        self.nav("订单管理")
        expect(self.page.get_by_role("button", name="退货收件（不回库）", exact=True)).to_be_visible()

    def test_pickup_return_does_not_offer_express_receipt(self):
        self.refunds[0]["status"] = "REQUESTED"
        self.order["delivery_mode"] = "PICKUP"
        self.open()
        self.nav("订单管理")
        expect(self.page.get_by_role("heading", name="退款审核")).to_be_visible()
        expect(self.page.get_by_role("button", name="退货收件（不回库）", exact=True)).to_have_count(0)

    def test_repeated_coupon_submission_is_not_sent_twice(self):
        self.hold_write_path = "/api/v1/merchant/coupons"
        self.open()
        self.nav("营销活动管理")
        form = self.page.locator("form").filter(has=self.page.get_by_role("button", name="创建优惠券", exact=True))
        form.get_by_label("活动名称", exact=True).fill("测试优惠券")
        form.get_by_label("开始", exact=True).fill("2026-10-02T08:00")
        form.get_by_label("结束", exact=True).fill("2026-10-03T08:00")
        form.evaluate("form => { form.dispatchEvent(new Event('submit', {cancelable:true})); form.dispatchEvent(new Event('submit', {cancelable:true})); }")
        self.page.wait_for_timeout(100)
        self.assertEqual(len(self.writes), 1)
        expect(form.get_by_role("button", name="创建优惠券", exact=True)).to_be_disabled()
        self.fulfill(self.held_writes.pop(), {})
        expect(self.page.get_by_text("优惠券已创建", exact=True)).to_be_visible()

    def test_latest_request_wins_when_revisiting_same_page(self):
        self.open()
        self.hold_orders = True
        self.nav("订单管理")
        self.page.wait_for_timeout(100)
        self.nav("商品管理")
        expect(self.page.get_by_role("heading", name="测试红茶", exact=True)).to_be_visible()
        self.nav("订单管理")
        self.page.wait_for_timeout(100)
        self.assertEqual(len(self.held_orders), 2)
        newest = {**self.order, "order_no": "NEWEST-ORDER"}
        self.fulfill(self.held_orders[1], [newest])
        expect(self.page.get_by_text("NEWEST-ORDER", exact=False)).to_be_visible()
        self.fulfill(self.held_orders[0], [self.order])
        self.page.wait_for_timeout(150)
        expect(self.page.get_by_text("NEWEST-ORDER", exact=False)).to_be_visible()

    def test_order_page_fits_mobile_width(self):
        self.page.set_viewport_size({"width": 390, "height": 844})
        self.open()
        self.nav("订单管理")
        expect(self.page.get_by_text("测试收件人", exact=False)).to_be_visible()
        self.assertLessEqual(self.page.evaluate("document.documentElement.scrollWidth"), 390)
        if os.environ.get("MERCHANT_TEST_ARTIFACTS"):
            self.page.screenshot(path=str(Path(os.environ["MERCHANT_TEST_ARTIFACTS"]) / "merchant-order-mobile.png"), full_page=True)


if __name__ == "__main__":
    unittest.main(verbosity=2)
