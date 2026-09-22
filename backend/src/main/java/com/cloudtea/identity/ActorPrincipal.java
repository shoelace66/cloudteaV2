package com.cloudtea.identity;

import java.util.Set;

public record ActorPrincipal(String actorId, String tenantId, String storeId, Set<String> roles) {
    public boolean hasRole(String role) { return roles.contains(role); }
}
