package com.cloudtea.identity;

import com.cloudtea.shared.api.ApiException;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;

import java.util.*;

@RestController
@RequestMapping("/api/v1")
public class CustomerPasswordController {
    private final JdbcClient jdbc;private final ActorContext actors;private final WechatIdentityService identities;private final PasswordLoginService policy;
    private final BCryptPasswordEncoder encoder=new BCryptPasswordEncoder(12);
    private final String dummy=encoder.encode(UUID.randomUUID().toString());
    public CustomerPasswordController(JdbcClient jdbc,ActorContext actors,WechatIdentityService identities,PasswordLoginService policy){this.jdbc=jdbc;this.actors=actors;this.identities=identities;this.policy=policy;}
    @PutMapping("/me/password") @Transactional
    Map<String,Object> bind(@Valid @RequestBody Bind r){var a=actors.requireCustomer();String hash=policy.encode(r.password());
        var previous=jdbc.sql("SELECT username,password_hash FROM customer_credential WHERE user_id=:user::uuid FOR UPDATE")
                .param("user",a.actorId()).query().listOfRows();
        if(!previous.isEmpty()&&(!previous.getFirst().get("username").equals(r.username())||r.currentPassword()==null||!encoder.matches(r.currentPassword(),previous.getFirst().get("password_hash").toString())))
            throw new ApiException(HttpStatus.FORBIDDEN,"CURRENT_PASSWORD_REQUIRED","修改账号密码需验证原密码，登录名不能更改");
        try{jdbc.sql("INSERT INTO customer_credential(user_id,username,password_hash) VALUES (:user::uuid,:name,:hash) ON CONFLICT(user_id) DO UPDATE SET password_hash=:hash,failed_attempts=0,locked_until=NULL,updated_at=now()")
                .param("user",a.actorId()).param("name",r.username()).param("hash",hash).update();}
        catch(org.springframework.dao.DuplicateKeyException ex){throw new ApiException(HttpStatus.CONFLICT,"USERNAME_EXISTS","该登录名已被使用");}
        return Map.of("username",r.username(),"status","BOUND");}
    public record Bind(@NotBlank @Pattern(regexp="[a-zA-Z0-9_.-]{3,64}")String username,@NotBlank String password,String currentPassword){}
    @PostMapping("/public/customer-login") @Transactional(noRollbackFor=ApiException.class)
    Map<String,Object> login(@Valid @RequestBody Login r){
        var rows=jdbc.sql("SELECT c.user_id,c.password_hash,(c.locked_until>now()) locked,u.status FROM customer_credential c JOIN platform_user u ON u.id=c.user_id WHERE c.username=:name FOR UPDATE OF c")
                .param("name",r.username()).query().listOfRows();var row=rows.isEmpty()?Map.<String,Object>of():rows.getFirst();
        boolean matches=encoder.matches(r.password(),row.isEmpty()?dummy:row.get("password_hash").toString());
        if(Boolean.TRUE.equals(row.get("locked")))throw new ApiException(HttpStatus.TOO_MANY_REQUESTS,"LOGIN_LOCKED","登录尝试过多，请稍后重试");
        if(!matches||!"ACTIVE".equals(row.get("status"))){if(!rows.isEmpty())jdbc.sql("UPDATE customer_credential SET failed_attempts=failed_attempts+1,locked_until=CASE WHEN failed_attempts+1>=5 THEN now()+interval '15 minutes' ELSE locked_until END WHERE username=:name")
                .param("name",r.username()).update();throw new ApiException(HttpStatus.UNAUTHORIZED,"LOGIN_INVALID","账号或密码错误");}
        jdbc.sql("UPDATE customer_credential SET failed_attempts=0,locked_until=NULL WHERE username=:name").param("name",r.username()).update();
        var binding=jdbc.sql("SELECT app_id,tenant_id::text,default_store_id::text FROM wechat_app_binding WHERE status='ACTIVE' AND tenant_id=(SELECT tenant_id FROM store WHERE id=:store) LIMIT 1")
                .param("store",r.storeId()).query().listOfRows().stream().findFirst().orElseThrow(()->new ApiException(HttpStatus.CONFLICT,"STORE_UNAVAILABLE","当前门店未绑定小程序"));
        String tenant=binding.get("tenant_id").toString();identities.requireStore(tenant,r.storeId().toString());
        return identities.issue((UUID)row.get("user_id"),tenant,r.storeId().toString(),binding.get("app_id").toString(),1);
    }
    public record Login(@NotBlank String username,@NotBlank String password,@NotNull UUID storeId){}
}
