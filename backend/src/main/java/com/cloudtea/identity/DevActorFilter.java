package com.cloudtea.identity;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.util.List;
import java.util.Set;

@Component
public class DevActorFilter extends OncePerRequestFilter {
    private static final String TENANT = "10000000-0000-0000-0000-000000000001";
    private static final String STORE = "20000000-0000-0000-0000-000000000001";
    private final boolean enabled;

    public DevActorFilter(@Value("${cloudtea.security.dev-auth-enabled:false}") boolean enabled) {
        this.enabled = enabled;
    }

    @Override
    protected boolean shouldNotFilterAsyncDispatch() { return false; }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        String alias = request.getHeader("X-Dev-Actor");
        if (enabled && alias != null && SecurityContextHolder.getContext().getAuthentication() == null) {
            ActorPrincipal actor = switch (alias) {
                case "owner" -> new ActorPrincipal("30000000-0000-0000-0000-000000000001", TENANT, STORE, Set.of("OWNER", "STAFF"));
                case "staff" -> new ActorPrincipal("30000000-0000-0000-0000-000000000002", TENANT, STORE, Set.of("STAFF"));
                case "customer" -> new ActorPrincipal("30000000-0000-0000-0000-000000000003", TENANT, STORE, Set.of("CUSTOMER"));
                case "admin" -> new ActorPrincipal("30000000-0000-0000-0000-000000000099", "", "", Set.of("ADMIN"));
                default -> null;
            };
            if (actor != null) {
                var authorities = actor.roles().stream().map(role -> new SimpleGrantedAuthority("ROLE_" + role)).toList();
                SecurityContextHolder.getContext().setAuthentication(
                        UsernamePasswordAuthenticationToken.authenticated(actor, "N/A", authorities));
            }
        }
        chain.doFilter(request, response);
    }
}
