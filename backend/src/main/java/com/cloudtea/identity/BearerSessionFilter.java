package com.cloudtea.identity;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.*;

@Component
public class BearerSessionFilter extends OncePerRequestFilter {
    private final JdbcClient jdbc;
    public BearerSessionFilter(JdbcClient jdbc){this.jdbc=jdbc;}
    @Override protected boolean shouldNotFilterAsyncDispatch(){return false;}
    @Override protected void doFilterInternal(HttpServletRequest request,HttpServletResponse response,FilterChain chain)throws ServletException,IOException{
        String auth=request.getHeader("Authorization");
        if(auth!=null&&auth.startsWith("Bearer ")&&SecurityContextHolder.getContext().getAuthentication()==null){
            String token=auth.substring(7).trim();if(token.length()>=32){
                var admin=jdbc.sql("""
                    SELECT a.id::text FROM admin_session s JOIN admin_account a ON a.id=s.admin_id
                    WHERE s.token_hash=:hash AND s.expires_at>now() AND s.revoked_at IS NULL AND a.status='ACTIVE'
                    """).param("hash",sha(token)).query(String.class).optional();
                if(admin.isPresent()) {
                    var actor=new ActorPrincipal(admin.get(),"","",Set.of("ADMIN"));
                    SecurityContextHolder.getContext().setAuthentication(UsernamePasswordAuthenticationToken.authenticated(
                            actor,"N/A",List.of(new SimpleGrantedAuthority("ROLE_ADMIN"))));
                } else {
                var row=jdbc.sql("""
                    SELECT s.id,s.client_type,s.app_id,s.scope_version,s.user_id::text,s.tenant_id::text,s.store_id::text,
                           coalesce(array_agg(m.role) FILTER(WHERE m.role IS NOT NULL),'{}') roles
                    FROM business_session s JOIN platform_user u ON u.id=s.user_id AND u.status='ACTIVE'
                    JOIN tenant t ON t.id=s.tenant_id AND t.status='ACTIVE'
                    JOIN store st ON st.id=s.store_id AND st.tenant_id=s.tenant_id AND st.status='ACTIVE'
                    LEFT JOIN staff_membership m ON m.user_id=s.user_id AND m.tenant_id=s.tenant_id AND m.store_id=s.store_id AND m.status='ACTIVE'
                    WHERE s.token_hash=:hash AND s.expires_at>now() AND s.revoked_at IS NULL
                    GROUP BY s.id
                    """).param("hash",sha(token)).query((rs,n)->{
                        Set<String> roles=new HashSet<>();java.sql.Array arr=rs.getArray("roles");if(arr!=null)roles.addAll(Arrays.asList((String[])arr.getArray()));roles.add("CUSTOMER");
                        return Map.entry(new ActorPrincipal(rs.getString("user_id"),rs.getString("tenant_id"),rs.getString("store_id"),Set.copyOf(roles)),
                                new AuthenticatedSessionContext.Session(rs.getObject("id",UUID.class),rs.getString("client_type"),rs.getString("app_id"),rs.getLong("scope_version")));
                    }).optional();
                row.ifPresent(entry->{var actor=entry.getKey();var grants=actor.roles().stream().map(x->new SimpleGrantedAuthority("ROLE_"+x)).toList();var authentication=UsernamePasswordAuthenticationToken.authenticated(actor,"N/A",grants);authentication.setDetails(entry.getValue());SecurityContextHolder.getContext().setAuthentication(authentication);});
                }
            }
        }
        chain.doFilter(request,response);
    }
    static String sha(String v){try{return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(v.getBytes(StandardCharsets.UTF_8)));}catch(Exception e){throw new IllegalStateException(e);}}
}
