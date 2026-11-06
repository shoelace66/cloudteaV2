package com.cloudtea.commerce;

import com.cloudtea.shared.api.ApiException;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import java.util.LinkedHashMap;
import java.util.Map;

@Service
public class MembershipService {
    public static final int CHECK_IN_POINTS=5;
    private final JdbcClient jdbc;
    public MembershipService(JdbcClient jdbc){this.jdbc=jdbc;}
    public static String level(long growth){return growth>=200000?"TEA_MASTER":growth>=50000?"TEA_REGULAR":"TEA_FRIEND";}
    public static String levelText(String level){return switch(level){case "TEA_MASTER"->"雅集会员";case "TEA_REGULAR"->"知茶客";default->"茶友";};}

    public Map<String,Object> summary(String tenant,String customer){
        var result=new LinkedHashMap<String,Object>(jdbc.sql("""
                SELECT m.level,m.points_balance,m.points_balance AS "pointsBalance",
                    m.points_adjustment_debt AS "adjustmentDebt",m.growth_fen AS "growthFen",m.status,m.joined_at,
                    (SELECT coalesce(sum(p.net_paid_fen),0) FROM points_order_projection p
                        JOIN customer_order o ON o.tenant_id=p.tenant_id AND o.id=p.order_id
                        WHERE p.tenant_id=m.tenant_id AND p.customer_id=m.customer_id AND o.payment_mode='DEMO') AS "demoGrowthFen"
                FROM membership m WHERE m.tenant_id=:t::uuid AND m.customer_id=:c::uuid
                """)
                .param("t",tenant).param("c",customer).query().listOfRows().stream().findFirst().orElse(Map.of("level","TEA_FRIEND","points_balance",0L,"pointsBalance",0L,"adjustmentDebt",0L,"growthFen",0L,"status","NOT_JOINED")));
        long growth=((Number)result.get("growthFen")).longValue();String level=level(growth);
        long demoGrowth=((Number)result.getOrDefault("demoGrowthFen",0L)).longValue();
        result.put("demoGrowthFen",demoGrowth);result.put("verifiedGrowthFen",Math.max(0,growth-demoGrowth));
        result.put("level",level);result.put("levelText",levelText(level));result.put("ruleVersion","PAID_DEMO_GROWTH_V3");
        result.put("nextLevelText",growth>=200000?"":levelText(growth>=50000?"TEA_MASTER":"TEA_REGULAR"));
        result.put("nextLevelAtFen",growth>=200000?0: growth>=50000?200000:50000);
        result.put("remainingGrowthFen",growth>=200000?0:Math.max(0,(growth>=50000?200000:50000)-growth));
        result.put("checkInPoints",CHECK_IN_POINTS);result.put("checkInTimeZone","Asia/Shanghai");
        result.put("checkedInToday",jdbc.sql("SELECT EXISTS(SELECT 1 FROM points_ledger WHERE tenant_id=:t::uuid AND customer_id=:c::uuid AND reason='DAILY_CHECK_IN' AND adjustment_key=((statement_timestamp() AT TIME ZONE 'Asia/Shanghai')::date)::text)")
                .param("t",tenant).param("c",customer).query(Boolean.class).single());
        return result;
    }

    @Transactional
    public Map<String,Object> checkIn(String tenant,String customer){
        jdbc.sql("INSERT INTO membership(id,tenant_id,customer_id,status) VALUES(gen_random_uuid(),:t::uuid,:c::uuid,'ACTIVE') ON CONFLICT(tenant_id,customer_id) DO NOTHING")
                .param("t",tenant).param("c",customer).update();
        var account=jdbc.sql("SELECT status,points_balance,points_adjustment_debt FROM membership WHERE tenant_id=:t::uuid AND customer_id=:c::uuid FOR UPDATE")
                .param("t",tenant).param("c",customer).query().singleRow();
        if(!"ACTIVE".equals(account.get("status")))throw new ApiException(HttpStatus.CONFLICT,"MEMBERSHIP_DISABLED","会员账户已停用，请联系门店");
        // The database clock determines the day after the wallet lock has been acquired.
        String day=jdbc.sql("SELECT ((statement_timestamp() AT TIME ZONE 'Asia/Shanghai')::date)::text").query(String.class).single();
        var previous=jdbc.sql("SELECT points,debt_change FROM points_ledger WHERE tenant_id=:t::uuid AND customer_id=:c::uuid AND reason='DAILY_CHECK_IN' AND adjustment_key=:day")
                .param("t",tenant).param("c",customer).param("day",day).query().listOfRows().stream().findFirst();
        if(previous.isPresent())return Map.of("day",day,"awardedPoints",CHECK_IN_POINTS,"balanceAdded",previous.get().get("points"),"debtOffset",-((Number)previous.get().get("debt_change")).longValue(),"replayed",true,"membership",summary(tenant,customer));
        long balance=((Number)account.get("points_balance")).longValue(),debt=((Number)account.get("points_adjustment_debt")).longValue();
        long offset=Math.min(CHECK_IN_POINTS,debt),added=CHECK_IN_POINTS-offset;
        jdbc.sql("UPDATE membership SET points_balance=:balance,points_adjustment_debt=:debt,revision=revision+1 WHERE tenant_id=:t::uuid AND customer_id=:c::uuid")
                .param("balance",Math.addExact(balance,added)).param("debt",debt-offset).param("t",tenant).param("c",customer).update();
        jdbc.sql("INSERT INTO points_ledger(tenant_id,customer_id,points,reason,balance_after,adjustment_key,debt_change) VALUES(:t::uuid,:c::uuid,:points,'DAILY_CHECK_IN',:balance,:day,:debt)")
                .param("t",tenant).param("c",customer).param("points",added).param("balance",balance+added).param("day",day).param("debt",-offset).update();
        return Map.of("day",day,"awardedPoints",CHECK_IN_POINTS,"balanceAdded",added,"debtOffset",offset,"replayed",false,"membership",summary(tenant,customer));
    }
}
