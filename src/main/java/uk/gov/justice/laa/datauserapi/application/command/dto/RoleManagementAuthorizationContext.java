package uk.gov.justice.laa.datauserapi.application.command.dto;

import java.util.Set;
import java.util.UUID;
import uk.gov.justice.laa.datauserapi.contracts.domain.UserType;
import uk.gov.justice.laa.datauserapi.model.Permission;

public record RoleManagementAuthorizationContext(
        boolean targetFound,
        UUID targetProfileId,
        UserType targetUserType,
        UUID targetFirmId,
        Set<Permission> requiredPermissions,
        boolean requireProfileVisibility) {
    public RoleManagementAuthorizationContext {
        requiredPermissions = Set.copyOf(requiredPermissions);
    }

    public static RoleManagementAuthorizationContext missing() {
        return new RoleManagementAuthorizationContext(false, null, null, null, Set.of(), false);
    }
}
