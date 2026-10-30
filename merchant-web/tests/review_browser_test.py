"""Review UI acceptance; intercepted API responses, no model or business writes."""
import copy
import json
import os
import unittest
from urllib.parse import urlparse, parse_qs
from playwright.sync_api import expect
from merchant_browser_test import MerchantBrowserTests


class ReviewBrowserTests(MerchantBrowserTests):
    def setUp(self):
        super().setUp()
        self.policy = {"enabled": False, "revision": 0, "modelAvailable": True, "pendingCount": 0}
        self.reviews = [{"id": "review-1", "rating": 5, "content": "茶香清晰，包装完整。", "createdAt": "2026-10-30T10:00:00Z",
                         "orderId": "o1", "orderNo": "CT-ORDER-1", "customerName": "测试茶友", "productNames": "测试红茶100g",
                         "replyContent": None, "replySource": None, "repliedAt": None, "replyRevision": 0, "replyStatus": "MANUAL", "replyError": None}]
        self.reject_reply = False

    def route(self, route):
        request = route.request
        path = urlparse(request.url).path
        if path == "/api/v1/merchant/review-reply-policy":
            if request.method == "PUT":
                self.policy.update(enabled=request.post_data_json["enabled"], revision=self.policy["revision"] + 1)
                self.writes.append((path, request.post_data_json))
            return self.fulfill(route, copy.deepcopy(self.policy))
        if path == "/api/v1/merchant/reviews":
            query = parse_qs(urlparse(request.url).query)
            page = int(query.get("page", ["1"])[0])
            selected = query.get("filter", ["ALL"])[0]
            rows = [r for r in self.reviews if selected == "ALL" or bool(r["replyContent"]) == (selected == "REPLIED")]
            return self.fulfill(route, {"items": copy.deepcopy(rows[(page-1)*20:page*20]), "total": len(rows), "page": page, "pageSize": 20})
        if path.endswith("/reply") and path.startswith("/api/v1/merchant/reviews/"):
            self.writes.append((path, request.post_data_json))
            if self.reject_reply:
                self.reviews[0].update(replyContent="其他店员已回复", replyRevision=1, replySource="MANUAL", replyStatus="REPLIED")
                return self.fulfill(route, {"error": {"code": "REVIEW_STATE_CONFLICT", "message": "回复已更新，请刷新后核对"}}, 409)
            self.reviews[0].update(replyContent=request.post_data_json["content"], replyRevision=self.reviews[0]["replyRevision"]+1,
                                   replySource="MANUAL", replyStatus="REPLIED", repliedAt="2026-10-30T10:05:00Z")
            return self.fulfill(route, {"revision": self.reviews[0]["replyRevision"]})
        if path.endswith("/retry") and path.startswith("/api/v1/merchant/reviews/"):
            self.writes.append((path, None)); self.reviews[0]["replyStatus"] = "QUEUED"
            return self.fulfill(route, {"status": "QUEUED"})
        return super().route(route)

    def open_reviews(self):
        self.open(); self.nav("订单管理")
        self.page.get_by_role("navigation", name="订单管理分类").get_by_role("button", name="顾客评价").click()
        expect(self.page.get_by_role("heading", name="顾客评价", exact=True)).to_be_visible()
        expect(self.page.get_by_text("茶香清晰，包装完整。", exact=True)).to_be_visible()

    def test_reviews_manual_publish_and_modify(self):
        self.open_reviews()
        self.page.get_by_role("button", name="人工回复", exact=True).click()
        self.page.get_by_label("人工回复", exact=True).fill("谢谢您分享真实感受。")
        self.page.get_by_role("button", name="发布回复", exact=True).click()
        expect(self.page.get_by_text("谢谢您分享真实感受。", exact=True)).to_be_visible()
        self.page.get_by_role("button", name="修改回复", exact=True).click()
        self.page.get_by_label("修改回复", exact=True).fill("感谢您的建议，期待再次相见。")
        self.page.get_by_role("button", name="发布回复", exact=True).click()
        expect(self.page.get_by_text("感谢您的建议，期待再次相见。", exact=True)).to_be_visible()
        self.assertEqual([body["revision"] for path, body in self.writes if path.endswith("/reply")], [0, 1])

    def test_reviews_owner_switch_and_staff_manual_access(self):
        self.open_reviews(); self.page.once("dialog", lambda dialog: dialog.accept())
        self.page.get_by_role("switch").click()
        expect(self.page.get_by_role("switch")).to_have_attribute("aria-checked", "true")
        self.page.get_by_role("switch").click()
        expect(self.page.get_by_role("switch")).to_have_attribute("aria-checked", "false")
        self.role = "STAFF"; self.page.reload(); self.page.wait_for_load_state("networkidle")
        self.nav("订单管理"); self.page.get_by_role("button", name="顾客评价", exact=True).click()
        expect(self.page.get_by_role("switch")).to_have_count(0)
        expect(self.page.get_by_role("button", name="人工回复", exact=True)).to_be_enabled()

    def test_reviews_no_model_and_failure_retry(self):
        self.policy["modelAvailable"] = False; self.open_reviews()
        expect(self.page.get_by_role("switch")).to_be_disabled()
        expect(self.page.get_by_text("文本模型未配置或已停用", exact=False)).to_be_visible()
        self.policy.update(enabled=True, modelAvailable=True)
        self.reviews[0].update(replyStatus="FAILED", replyError="模型超时，请重试")
        self.page.get_by_role("button", name="刷新评价", exact=True).click()
        self.page.get_by_role("button", name="重试 AI 回复", exact=True).click()
        expect(self.page.get_by_text("等待 AI 回复", exact=True)).to_be_visible()

    def test_reviews_conflict_keeps_draft_until_explicit_reconfirmation(self):
        self.open_reviews(); self.reject_reply = True
        self.page.get_by_role("button", name="人工回复", exact=True).click()
        self.page.get_by_label("人工回复", exact=True).fill("保留我的草稿")
        self.page.get_by_role("button", name="发布回复", exact=True).click()
        expect(self.page.get_by_text("其他店员已回复", exact=True)).to_be_visible()
        expect(self.page.get_by_role("textbox")).to_have_value("保留我的草稿")
        expect(self.page.get_by_role("button", name="发布回复", exact=True)).to_be_disabled()
        self.reject_reply = False
        self.page.get_by_role("button", name="按最新回复继续编辑", exact=True).click()
        self.page.get_by_role("button", name="发布回复", exact=True).click()
        expect(self.page.get_by_text("保留我的草稿", exact=True)).to_be_visible()

    def test_reviews_filter_pagination_and_small_viewport(self):
        self.reviews += [{**self.reviews[0], "id": f"review-{i}", "content": f"第{i}条评价"} for i in range(2, 24)]
        self.open_reviews(); expect(self.page.locator(".review-card")).to_have_count(20)
        self.page.get_by_role("button", name="下一页", exact=True).click()
        expect(self.page.locator(".review-card")).to_have_count(3)
        self.page.get_by_label("评价筛选").select_option("REPLIED")
        expect(self.page.get_by_text("当前筛选下暂无评价。", exact=True)).to_be_visible()
        self.page.get_by_label("评价筛选").select_option("ALL")
        self.page.set_viewport_size({"width": 390, "height": 844})
        self.assertTrue(self.page.evaluate("document.documentElement.scrollWidth <= innerWidth + 1"))

    def test_reviews_ai_source_and_screenshot(self):
        self.policy["enabled"] = True
        self.reviews[0].update(replyContent="谢谢您分享品茶体验，期待下次相见。", replySource="AI", replyStatus="REPLIED", replyRevision=1)
        self.open_reviews(); expect(self.page.locator(".merchant-reply b")).to_have_text("AI 自动回复")
        if os.environ.get("REVIEW_SCREENSHOT"):
            self.page.screenshot(path=os.environ["REVIEW_SCREENSHOT"], full_page=True)


if __name__ == "__main__":
    unittest.main(defaultTest="ReviewBrowserTests")
