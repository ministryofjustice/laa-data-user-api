package uk.gov.justice.laa.datauserapi.application.command.dto;

import java.util.Set;
import java.util.UUID;
import uk.gov.justice.laa.datauserapi.model.Permission;

public record RoleManagementAuthorizationContext(
        boolean targetFound,
        UUID targetFirmId,
        Set<Permission> requiredPermissions) {
    public RoleManagementAuthorizationContext {
        requiredPermissions = Set.copyOf(requiredPermissions);
    }

    public static RoleManagementAuthorizationContext missing() {
        return new RoleManagementAuthorizationContext(false, null, Set.of());
    }
}
