package com.cloudtea.customeragent;

import com.cloudtea.identity.ActorPrincipal;
import com.cloudtea.shared.api.ApiException;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import java.time.Instant;
import java.util.*;
import static com.cloudtea.customeragent.AgentRepository.*;

@Service
public class AgentActionService {
    private final AgentRepository db;
    private final AgentBusinessTools tools;
    public AgentActionService(AgentRepository db,AgentBusinessTools tools){this.db=db;this.tools=tools;}

    @Transactional public Map<String,Object> manualHandoff(ActorPrincipal a,UUID conversation,String subject,String description){
        db.checkLive(a);db.conversation(a,conversation,true);
        var existing=db.scoped("SELECT * FROM customer_agent_action WHERE "+SCOPE+" AND conversation_id=:id AND type='REQUEST_HANDOFF' AND status='PENDING' AND expires_at>now() ORDER BY created_at LIMIT 1",a)
                .param("id",conversation).query().listOfRows().stream().findFirst();
        return existing.map(db::actionView).orElseGet(()->db.propose(a,conversation,null,null,"REQUEST_HANDOFF",tools.handoffPayload(a,conversation,subject,description,"顾客主动联系商家")));
    }
    @Transactional public Map<String,Object> decide(ActorPrincipal a,UUID action,boolean confirm){
        db.checkLive(a);
        // Lock conversation then run then action consistently with worker and deletion.
        var target=db.scoped("SELECT * FROM customer_agent_action WHERE id=:id AND "+SCOPE,a).param("id",action).query().listOfRows().stream().findFirst().orElseThrow(()->missing("操作卡不存在"));
        UUID conversation=id(target,"conversation_id");db.conversation(a,conversation,true);
        UUID run=target.get("run_id")==null?null:id(target,"run_id");
        Map<String,Object> runRow=run==null?null:db.run(a,run,true);
        var row=db.scoped("SELECT * FROM customer_agent_action WHERE id=:id AND "+SCOPE+" FOR UPDATE",a).param("id",action).query().singleRow();
        if(!"PENDING".equals(row.get("status")))return db.actionView(row);
        if(runRow!=null && !ACTIVE.contains(runRow.get("status")))throw conflict("AGENT_NOT_ACTIVE","任务已结束，不能再执行操作");
        String status=instant(row.get("expires_at")).isBefore(Instant.now())?"EXPIRED":confirm?"CONFIRMED":"DISMISSED";
        Object result=Map.of();
        if("CONFIRMED".equals(status)) {
            var p=db.read(row.get("payload"));
            switch(row.get("type").toString()) {
                case "NAVIGATE" -> {
                    String page=p.path("page").asText();if(!AgentToolPolicy.PAGES.contains(page))throw AgentToolPolicy.bad("页面不在允许列表");result=Map.of("page",page);
                }
                case "ORDER_PREFILL" -> {
                    UUID sku=AgentToolPolicy.uuid(p,"skuId");int qty=AgentToolPolicy.number(p,"quantity",1,1,99);
                    tools.liveSku(a,sku,qty);result=Map.of("page","product","skuId",sku.toString(),"quantity",qty);
                }
                case "CART_ADD" -> {
                    UUID sku=AgentToolPolicy.uuid(p,"skuId");int qty=AgentToolPolicy.number(p,"quantity",1,1,99);tools.liveSku(a,sku,qty);
                    db.scoped("INSERT INTO cart_item(tenant_id,store_id,customer_id,sku_id,quantity) VALUES (:tenant::uuid,:store::uuid,:customer::uuid,:sku,:qty) ON CONFLICT(tenant_id,store_id,customer_id,sku_id) DO UPDATE SET quantity=:qty,updated_at=now()",a)
                            .param("sku",sku).param("qty",qty).update();result=Map.of("skuId",sku.toString(),"quantity",qty);
                }
                case "ADDRESS_SAVE" -> {
                    UUID address=UUID.randomUUID();db.scoped("INSERT INTO customer_address(id,tenant_id,customer_id,recipient,phone,province,city,district,detail) VALUES (:id,:tenant::uuid,:customer::uuid,:recipient,:phone,:province,:city,:district,:detail)",a)
                            .param("id",address).param("recipient",AgentToolPolicy.text(p,"recipient",80)).param("phone",AgentToolPolicy.text(p,"phone",30))
                            .param("province",AgentToolPolicy.text(p,"province",80)).param("city",AgentToolPolicy.text(p,"city",80))
                            .param("district",p.path("district").asText("")).param("detail",AgentToolPolicy.text(p,"detail",300)).update();result=Map.of("addressId",address.toString());
                }
                case "PROFILE_UPDATE" -> {
                    String name=AgentToolPolicy.text(p,"displayName",80);db.jdbc().sql("UPDATE platform_user SET display_name=:name WHERE id=:actor::uuid")
                            .param("name",name).param("actor",a.actorId()).update();result=Map.of("displayName",name);
                }
                case "CREATE_TICKET","REQUEST_HANDOFF" -> {
                    UUID ticket=UUID.randomUUID();String subject=AgentToolPolicy.text(p,"subject",160),description=AgentToolPolicy.text(p,"description",2000);
                    db.scoped("""
                        INSERT INTO service_ticket(id,tenant_id,store_id,customer_id,subject,description,status,idempotency_key,request_hash)
                        VALUES(:id,:tenant::uuid,:store::uuid,:customer::uuid,:subject,:description,'OPEN',:key,:hash)
                        """,a).param("id",ticket).param("subject",subject).param("description",description).param("key","agent-action:"+action).param("hash",hash(subject+"\0"+description)).update();
                    if("REQUEST_HANDOFF".equals(row.get("type"))) {
                        UUID handoff=UUID.randomUUID();
                        db.scoped("""
                            INSERT INTO customer_agent_handoff(id,tenant_id,store_id,customer_id,conversation_id,ticket_id,context)
                            VALUES(:id,:tenant::uuid,:store::uuid,:customer::uuid,:conversation,:ticket,CAST(:context AS jsonb))
                            """,a).param("id",handoff).param("conversation",conversation).param("ticket",ticket).param("context",p.path("context").toString()).update();
                        result=Map.of("ticketId",ticket.toString(),"handoffId",handoff.toString());
                    } else result=Map.of("ticketId",ticket.toString());
                    db.audit(a,"AGENT_TICKET_CONFIRMED","service_ticket",ticket);
                }
                default -> throw AgentToolPolicy.bad("未知操作类型");
            }
        }
        db.jdbc().sql("UPDATE customer_agent_action SET status=:status,result=CAST(:result AS jsonb) WHERE id=:id").param("status",status).param("result",db.write(result)).param("id",action).update();
        var updated=db.scoped("SELECT * FROM customer_agent_action WHERE id=:id AND "+SCOPE,a).param("id",action).query().singleRow();
        if(runRow!=null)resume(runRow,updated);
        db.audit(a,"AGENT_ACTION_"+status,"customer_agent_action",action);return db.actionView(updated);
    }
    private void resume(Map<String,Object> run,Map<String,Object> action){
        UUID id=id(run,"id");var transcript=db.transcript(run.get("transcript"));
        for(var message:transcript)if("tool".equals(message.get("role")) && Objects.equals(message.get("tool_call_id"),action.get("provider_call_id")))message.put("content",db.write(db.actionView(action)));
        db.jdbc().sql("UPDATE customer_agent_tool_call SET observation=CAST(:o AS jsonb) WHERE run_id=:run AND provider_call_id=:call")
                .param("o",db.write(db.actionView(action))).param("run",id).param("call",action.get("provider_call_id")).update();
        boolean pending=db.jdbc().sql("SELECT count(*) FROM customer_agent_action WHERE run_id=:id AND status='PENDING'").param("id",id).query(Integer.class).single()>0;
        db.jdbc().sql("UPDATE customer_agent_run SET transcript=CAST(:t AS jsonb),status=:status,phase=:status,deadline_at=now()+interval '90 seconds',lease_until=null,fence=fence+1,revision=revision+1,updated_at=now() WHERE id=:id")
                .param("t",db.write(transcript)).param("status",pending?"WAITING_CONFIRMATION":"QUEUED").param("id",id).update();
    }
    @Transactional public void expirePending(){
        var candidates=db.jdbc().sql("SELECT * FROM customer_agent_action WHERE status='PENDING' AND expires_at<now() ORDER BY expires_at LIMIT 20").query().listOfRows();
        for(var action:candidates) {
            // Normal decision path rechecks expiry and ownership under locks.
            try{decide(db.actor(action),id(action,"id"),false);}catch(ApiException ex){
                db.jdbc().sql("UPDATE customer_agent_action SET status='EXPIRED' WHERE id=:id AND status='PENDING'").param("id",id(action,"id")).update();
            }
        }
    }
    List<Map<String,Object>> customerHandoffs(ActorPrincipal a,UUID conversation){
        return db.scoped("SELECT h.*,t.subject,t.status,u.display_name AS customer_name FROM customer_agent_handoff h JOIN service_ticket t ON t.id=h.ticket_id JOIN platform_user u ON u.id=h.customer_id WHERE h.tenant_id=:tenant::uuid AND h.store_id=:store::uuid AND h.customer_id=:customer::uuid AND h.conversation_id=:id ORDER BY h.created_at",a)
                .param("id",conversation).query().listOfRows().stream().map(this::handoffView).toList();
    }
    public List<Map<String,Object>> merchantHandoffs(ActorPrincipal a){
        requireMerchant(a);
        return db.scoped("SELECT h.*,t.subject,t.status,u.display_name AS customer_name FROM customer_agent_handoff h JOIN service_ticket t ON t.id=h.ticket_id JOIN platform_user u ON u.id=h.customer_id WHERE h.tenant_id=:tenant::uuid AND h.store_id=:store::uuid ORDER BY h.created_at DESC LIMIT 100",a)
                .query().listOfRows().stream().map(this::handoffView).toList();
    }
    @Transactional public Map<String,Object> reply(ActorPrincipal a,UUID handoff,UUID clientId,String text,boolean resolve){
        requireMerchant(a);
        var row=db.scoped("SELECT h.*,t.subject,t.status,u.display_name AS customer_name FROM customer_agent_handoff h JOIN service_ticket t ON t.id=h.ticket_id JOIN platform_user u ON u.id=h.customer_id WHERE h.id=:id AND h.tenant_id=:tenant::uuid AND h.store_id=:store::uuid FOR UPDATE OF h,t",a)
                .param("id",handoff).query().listOfRows().stream().findFirst().orElseThrow(()->missing("转人工请求不存在"));
        String requestHash=hash(text+"\0"+resolve);
        var existing=db.jdbc().sql("SELECT request_hash FROM customer_agent_handoff_message WHERE handoff_id=:h AND actor_id=:a::uuid AND client_message_id=:c")
                .param("h",handoff).param("a",a.actorId()).param("c",clientId).query(String.class).optional();
        if(existing.isPresent()) {
            if(!requestHash.equals(existing.get()))throw conflict("IDEMPOTENCY_CONFLICT","同一回复编号的内容不一致");return handoffView(row);
        }
        if(Set.of("CLOSED","RESOLVED").contains(row.get("status")))throw conflict("HANDOFF_RESOLVED","请求已解决，请通过新的工单继续跟进");
        db.jdbc().sql("INSERT INTO customer_agent_handoff_message(id,tenant_id,store_id,handoff_id,actor_id,client_message_id,request_hash,text) VALUES(:id,:t::uuid,:s::uuid,:h,:a::uuid,:c,:hash,:text)")
                .param("id",UUID.randomUUID()).param("t",a.tenantId()).param("s",a.storeId()).param("h",handoff).param("a",a.actorId()).param("c",clientId).param("hash",requestHash).param("text",text).update();
        String status=resolve?"RESOLVED":"IN_PROGRESS";
        db.jdbc().sql("UPDATE service_ticket SET status=:s,resolution_note=:text,assigned_to=:a::uuid,updated_at=now() WHERE id=:id")
                .param("s",status).param("text",text).param("a",a.actorId()).param("id",id(row,"ticket_id")).update();
        row.put("status",status);db.audit(a,"AGENT_HANDOFF_REPLIED","customer_agent_handoff",handoff);return handoffView(row);
    }
    private void requireMerchant(ActorPrincipal a){if(!a.hasRole("OWNER")&&!a.hasRole("STAFF"))throw new ApiException(HttpStatus.FORBIDDEN,"MERCHANT_PERMISSION_REQUIRED","需要商家权限");}
    private Map<String,Object> handoffView(Map<String,Object> row){
        String description=db.jdbc().sql("SELECT description FROM service_ticket WHERE id=:id").param("id",id(row,"ticket_id")).query(String.class).single();
        return Map.of("id",row.get("id").toString(),"ticketId",row.get("ticket_id").toString(),"subject",row.get("subject"),"description",description,"status",row.get("status"),
                "customerName",row.get("customer_name"),"context",db.read(row.get("context")),"createdAt",instant(row.get("created_at")).toString(),
                "messages",db.jdbc().sql("SELECT id::text,'MERCHANT' AS role,text,created_at AS \"createdAt\" FROM customer_agent_handoff_message WHERE handoff_id=:id ORDER BY created_at,id").param("id",id(row,"id")).query().listOfRows());
    }
}
