package com.cloudtea.customer;

import com.cloudtea.identity.ActorContext;
import com.cloudtea.identity.ActorPrincipal;
import com.cloudtea.shared.safety.ContentSafetyService;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.web.bind.annotation.*;

import java.util.Map;
import java.util.UUID;

@RestController
@RequestMapping("/api/v1")
public class PublicExperienceController {
    private final JdbcClient jdbc;private final ActorContext actors;private final ContentSafetyService safety;private final ObjectMapper json;
    public PublicExperienceController(JdbcClient jdbc,ActorContext actors,ContentSafetyService safety,ObjectMapper json){this.jdbc=jdbc;this.actors=actors;this.safety=safety;this.json=json;}
    @GetMapping("/public/scenes/{code}") Map<String,Object> scene(@PathVariable String code){return jdbc.sql("SELECT c.id,c.target_type,c.target_id::text,s.id::text store_id,s.tenant_id::text,s.name,s.address,s.latitude,s.longitude FROM store_scene_code c JOIN store s ON s.id=c.store_id AND s.tenant_id=c.tenant_id WHERE c.id=:code AND c.active AND(c.expires_at IS NULL OR c.expires_at>now()) AND s.status='ACTIVE'").param("code",code).query().listOfRows().stream().findFirst().orElse(Map.of("status","INVALID_OR_EXPIRED"));}
    @GetMapping("/public/share-cards/{id}") Map<String,Object> card(@PathVariable UUID id){return jdbc.sql("SELECT id::text,card_type,title,content::text,created_at FROM share_card WHERE id=:id AND visibility='PUBLIC' AND moderation_status='APPROVED'").param("id",id).query().listOfRows().stream().findFirst().orElse(Map.of("status","NOT_FOUND"));}
    @PostMapping("/share-cards") @ResponseStatus(HttpStatus.CREATED) Map<String,Object> create(@Valid @RequestBody ShareRequest r){ActorPrincipal a=actors.require();UUID id=UUID.randomUUID();String content=write(r.content());var review=safety.review(a,"share_card",id,r.title()+" "+content);String moderation=review.publicAllowed()?"APPROVED":"PENDING",visibility=review.publicAllowed()?"PUBLIC":"PRIVATE";jdbc.sql("INSERT INTO share_card(id,tenant_id,store_id,creator_id,card_type,title,content,visibility,moderation_status) VALUES (:id,:t::uuid,:s::uuid,:a::uuid,:type,:title,CAST(:content AS jsonb),:visibility,:moderation)").param("id",id).param("t",a.tenantId()).param("s",a.storeId()).param("a",a.actorId()).param("type",r.cardType()).param("title",r.title()).param("content",content).param("visibility",visibility).param("moderation",moderation).update();return Map.of("id",id.toString(),"path",review.publicAllowed()?"/pages/share/index?id="+id:"","moderationStatus",moderation,"reasons",review.reasons());}
    private String write(Object value){try{return json.writeValueAsString(value);}catch(Exception e){throw new IllegalArgumentException(e);}}
    public record ShareRequest(@Pattern(regexp="PRODUCT|BREW_EXPERIENCE|EVENT")String cardType,@NotBlank@Size(max=120)String title,@NotNull Object content){}
}
