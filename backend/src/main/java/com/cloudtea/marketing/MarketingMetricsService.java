package com.cloudtea.marketing;

import com.cloudtea.identity.ActorPrincipal;
import com.cloudtea.merchantworkflow.WorkflowPolicy;
import com.cloudtea.merchantworkflow.WorkflowRepository;
import org.springframework.stereotype.Service;
import java.sql.Timestamp;
import java.time.*;
import java.util.*;
import static com.cloudtea.merchantworkflow.WorkflowRepository.*;

@Service
public class MarketingMetricsService {
    private final WorkflowRepository db;
    public MarketingMetricsService(WorkflowRepository db){this.db=db;}
    public Map<String,Object> metrics(ActorPrincipal a,UUID campaign,Instant from,Instant to,String timezone) {
        WorkflowPolicy.owner(a);
        if(!"Asia/Shanghai".equals(timezone)||!to.isAfter(from)||Duration.between(from,to).compareTo(Duration.ofDays(31))>0)throw invalid("请选择最长31天的北京时间统计窗口");
        var row=db.scoped("SELECT revision,status FROM campaign WHERE id=:id AND "+SCOPE,a).param("id",campaign).query().listOfRows().stream().findFirst().orElseThrow(()->missing("CAMPAIGN_NOT_FOUND","活动不存在"));
        var values=new LinkedHashMap<>(db.scoped("""
            SELECT count(*) FILTER(WHERE e.type='IMPRESSION') AS "impressionPv",count(*) FILTER(WHERE e.type='CLICK') AS "clickPv",count(DISTINCT e.session_id) AS "sessionCount"
            FROM marketing_event e JOIN campaign_release r ON r.id=e.release_id AND r.tenant_id=e.tenant_id AND r.store_id=e.store_id
            WHERE e.tenant_id=:t::uuid AND e.store_id=:s::uuid AND r.campaign_id=:campaign AND e.received_at>=:start AND e.received_at<:end
            """,a).param("campaign",campaign).param("start",Timestamp.from(from)).param("end",Timestamp.from(to)).query().singleRow());
        var orders=db.scoped("""
            SELECT count(*) AS "createdOrders",
                count(*) FILTER(WHERE o.payment_mode<>'DEMO' AND EXISTS(SELECT 1 FROM payment_record p WHERE p.tenant_id=o.tenant_id AND p.order_id=o.id AND p.status='CONFIRMED' AND p.channel<>'DEMO')) AS "verifiedPaidOrders",
                coalesce(sum((SELECT coalesce(sum(p.amount_fen),0) FROM payment_record p WHERE p.tenant_id=o.tenant_id AND p.order_id=o.id AND p.status='CONFIRMED' AND p.channel<>'DEMO')) FILTER(WHERE o.payment_mode<>'DEMO'),0) AS "grossRevenueFen",
                coalesce(sum((SELECT coalesce(sum(r.amount_fen),0) FROM refund_record r WHERE r.tenant_id=o.tenant_id AND r.order_id=o.id AND r.status='SUCCEEDED')) FILTER(WHERE o.payment_mode<>'DEMO'),0) AS "completedRefundFen"
            FROM marketing_conversion cv JOIN marketing_touch mt ON mt.id=cv.touch_id AND mt.tenant_id=cv.tenant_id AND mt.store_id=cv.store_id
            JOIN customer_order o ON o.id=cv.business_id AND o.tenant_id=cv.tenant_id AND o.store_id=cv.store_id
            WHERE cv.tenant_id=:t::uuid AND cv.store_id=:s::uuid AND cv.business_type='ORDER' AND mt.campaign_id=:campaign AND cv.created_at>=:start AND cv.created_at<:end
            """,a).param("campaign",campaign).param("start",Timestamp.from(from)).param("end",Timestamp.from(to)).query().singleRow();values.putAll(orders);
        var bookings=db.scoped("""
            SELECT count(*) AS "createdBookings",count(*) FILTER(WHERE b.status='CHECKED_IN') AS "checkedInBookings"
            FROM marketing_conversion cv JOIN marketing_touch mt ON mt.id=cv.touch_id AND mt.tenant_id=cv.tenant_id AND mt.store_id=cv.store_id
            JOIN booking b ON b.id=cv.business_id AND b.tenant_id=cv.tenant_id AND b.store_id=cv.store_id
            WHERE cv.tenant_id=:t::uuid AND cv.store_id=:s::uuid AND cv.business_type='BOOKING' AND mt.campaign_id=:campaign AND cv.created_at>=:start AND cv.created_at<:end
            """,a).param("campaign",campaign).param("start",Timestamp.from(from)).param("end",Timestamp.from(to)).query().singleRow();values.putAll(bookings);
        long impressions=((Number)values.get("impressionPv")).longValue();values.put("clickThroughRate",impressions==0?null:((Number)values.get("clickPv")).doubleValue()/impressions);
        return Map.of("metricVersion","launch-marketing-v1","campaignId",campaign.toString(),"campaignRevision",row.get("revision"),"status",row.get("status"),
                "asOf",Instant.now().toString(),"window",Map.of("from",from.toString(),"to",to.toString(),"timezone",timezone),"values",values,
                "limitations",List.of("曝光为客户端至少50%可见持续1秒的PV，按eventId去重；不等于真实人数，未实施广告反作弊。",
                    "转化归因到当前用户24小时内携带的推广触点；订单和预约按创建时间窗口统计，收款、退款和核销反映这批业务的当前状态。",
                    "收款和退款排除DEMO；外部收银确认由商家登记。毛收款未扣退款，指标不代表营销增量收益。",
                    "没有站外曝光数据；社媒复制和下载不代表已对外发布。"));
    }
}
