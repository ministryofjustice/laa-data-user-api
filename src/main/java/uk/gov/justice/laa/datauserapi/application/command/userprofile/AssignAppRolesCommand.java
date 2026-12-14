package uk.gov.justice.laa.datauserapi.application.command.userprofile;

import jakarta.validation.constraints.NotNull;
import lombok.Builder;
import uk.gov.justice.laa.datauserapi.application.command.policy.RoleManagementPermissionPolicy;
import uk.gov.justice.laa.datauserapi.security.rbac.PolicyGuarded;

import java.util.Set;
import java.util.UUID;

@Builder
@PolicyGuarded(policies = RoleManagementPermissionPolicy.class)
public record AssignAppRolesCommand(@NotNull UUID userProfileId, @NotNull Set<UUID> appRoleIds)
        implements RoleManagementOperation {
    @Override
    public UUID targetUserProfileId() {
        return userProfileId;
    }

}
