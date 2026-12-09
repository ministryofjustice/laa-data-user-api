package uk.gov.justice.laa.datauserapi.application.command.userprofile;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import uk.gov.justice.laa.datauserapi.application.command.policy.CreateUserProfileAuthorizationPolicy;
import uk.gov.justice.laa.datauserapi.application.command.policy.CreateUserProfileRoleAssignmentPolicy;
import uk.gov.justice.laa.datauserapi.model.Permission;
import uk.gov.justice.laa.datauserapi.security.rbac.RequiresPermission;

import java.util.List;
import java.util.UUID;

@RequiresPermission(value = {
    Permission.DELEGATE_EXTERNAL_USER_ACCESS_INTERNAL,
    Permission.DELEGATE_EXTERNAL_USER_ACCESS
}, policies = {CreateUserProfileAuthorizationPolicy.class, CreateUserProfileRoleAssignmentPolicy.class})
public record CreateUserProfileCommand(
        @NotNull UUID userEntraObjectId,
        @NotNull UUID firmId,
        Boolean unrestrictedOfficeAccess,
        @Size(max = 500) List<@NotNull UUID> appRoleIds,
        @Size(max = 100) List<@NotNull UUID> officeIds
) {
}
