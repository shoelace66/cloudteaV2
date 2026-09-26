package com.cloudtea.identity;

import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.MediaType;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.AnonymousAuthenticationFilter;
import org.springframework.security.authorization.AuthorizationDecision;

import java.io.IOException;
import java.util.Map;
import java.util.UUID;

@Configuration
public class SecurityConfiguration {
    @Bean
    SecurityFilterChain securityFilterChain(HttpSecurity http, DevActorFilter devActorFilter, BearerSessionFilter bearerSessionFilter, ObjectMapper json) throws Exception {
        return http
                .csrf(csrf -> csrf.disable())
                .sessionManagement(session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .authorizeHttpRequests(auth -> auth
                        .requestMatchers("/error", "/actuator/health", "/api/v1/public/**", "/api/v1/auth/wechat", "/api/v1/payments/wechat/notify").permitAll()
                        .requestMatchers("/api/v1/admin/**").hasRole("ADMIN")
                        .requestMatchers("/api/v1/auth/me", "/api/v1/auth/logout").authenticated()
                        .anyRequest().access((authentication, context) -> {
                            var currentAuthentication = authentication.get();
                            // An administration session must never become a tenant/customer session.
                            return new AuthorizationDecision(currentAuthentication.getPrincipal() instanceof ActorPrincipal actor
                                    && !actor.hasRole("ADMIN"));
                        }))
                .exceptionHandling(errors -> errors
                        .authenticationEntryPoint((request, response, ex) ->
                                writeProblem(response, json, 401, "UNAUTHENTICATED", "请先登录", request.getHeader("X-Trace-Id")))
                        .accessDeniedHandler((request, response, ex) ->
                                writeProblem(response, json, 403, "ACCESS_DENIED", "当前账号没有访问权限", request.getHeader("X-Trace-Id"))))
                .addFilterBefore(bearerSessionFilter, AnonymousAuthenticationFilter.class)
                .addFilterBefore(devActorFilter, AnonymousAuthenticationFilter.class)
                .build();
    }

    private static void writeProblem(HttpServletResponse response, ObjectMapper json, int status,
                                     String code, String message, String requestedTraceId) throws IOException {
        String traceId = requestedTraceId == null || requestedTraceId.isBlank() ? UUID.randomUUID().toString() : requestedTraceId;
        response.setStatus(status);
        response.setCharacterEncoding("UTF-8");
        response.setContentType(MediaType.APPLICATION_JSON_VALUE);
        json.writeValue(response.getWriter(), Map.of(
                "error", Map.of("code", code, "message", message, "retryable", false),
                "traceId", traceId));
    }
}
