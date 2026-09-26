package com.cloudtea.admin;

import com.cloudtea.identity.ActorContext;
import com.cloudtea.identity.ActorPrincipal;
import com.cloudtea.identity.DevActorFilter;
import com.cloudtea.identity.PasswordLoginService;
import com.cloudtea.shared.api.ApiException;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.jdbc.core.simple.JdbcClient;

import java.util.List;
import java.util.Set;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

class AdministrationPermissionTest {
    private final ActorContext actors = new ActorContext();
    @AfterEach void clear() { SecurityContextHolder.clearContext(); }
    private void authenticate(String... roles) {
        SecurityContextHolder.getContext().setAuthentication(UsernamePasswordAuthenticationToken.authenticated(
                new ActorPrincipal("actor","tenant","store",Set.of(roles)),"N/A",List.of()));
    }
    @Test void ordinaryIdentitiesNeverAcquireAdministration() {
        for(String role:List.of("CUSTOMER","STAFF","OWNER")) {
            authenticate(role);
            assertThatThrownBy(actors::requireAdmin).isInstanceOfSatisfying(ApiException.class,
                    e->assertThat(e.code()).isEqualTo("ADMIN_PERMISSION_REQUIRED"));
        }
    }
    @Test void administrationDoesNotAcquireMerchantOrCustomerPrivileges() {
        authenticate("ADMIN");
        assertThat(actors.requireAdmin().roles()).containsExactly("ADMIN");
        assertThatThrownBy(actors::requireMerchant).isInstanceOf(ApiException.class);
        assertThatThrownBy(actors::requireOwner).isInstanceOf(ApiException.class);
        assertThatThrownBy(actors::requireCustomer).isInstanceOf(ApiException.class);
    }
    @Test void missingAuthenticationReturnsStructuredUnauthorized() {
        assertThatThrownBy(actors::require).isInstanceOfSatisfying(ApiException.class,
                e->assertThat(e.code()).isEqualTo("UNAUTHENTICATED"));
    }
    @Test void devAdminIsDisabledByDefaultAndHasNoTenantRole() throws Exception {
        var request=new MockHttpServletRequest();request.addHeader("X-Dev-Actor","admin");
        new DevActorFilter(false).doFilter(request,new MockHttpServletResponse(),(r,s)->{});
        assertThat(SecurityContextHolder.getContext().getAuthentication()).isNull();
        new DevActorFilter(true).doFilter(request,new MockHttpServletResponse(),(r,s)->{});
        var actor=actors.requireAdmin();
        assertThat(actor.roles()).containsExactly("ADMIN");assertThat(actor.tenantId()).isEmpty();assertThat(actor.storeId()).isEmpty();
    }
    @Test void bootstrapDoesNotShipDefaultCredentials() {
        var jdbc=mock(JdbcClient.class);
        new AdminBootstrap(jdbc,"","").run(null);
        verifyNoInteractions(jdbc);
        assertThatThrownBy(()->new AdminBootstrap(jdbc,"admin","plaintext-password").run(null)).isInstanceOf(IllegalStateException.class);
        verifyNoInteractions(jdbc);
    }
    @Test void shortOrTruncatedPasswordsAreRejected() {
        var passwords=new PasswordLoginService(mock(JdbcClient.class));
        assertThatThrownBy(()->passwords.encode("short")).isInstanceOf(ApiException.class);
        assertThatThrownBy(()->passwords.encode("茶".repeat(25))).isInstanceOf(ApiException.class);
        assertThat(passwords.encode("verification-only-password")).startsWith("$2a$12$");
    }
}
