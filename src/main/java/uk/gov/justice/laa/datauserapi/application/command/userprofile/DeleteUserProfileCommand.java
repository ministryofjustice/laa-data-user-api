package uk.gov.justice.laa.datauserapi.application.command.userprofile;

import jakarta.validation.constraints.NotNull;
import uk.gov.justice.laa.datauserapi.application.command.policy.DeleteUserProfileAuthorizationPolicy;
import uk.gov.justice.laa.datauserapi.model.Permission;
import uk.gov.justice.laa.datauserapi.security.rbac.RequiresPermission;

import java.util.UUID;

@RequiresPermission(value = {
    Permission.DELEGATE_EXTERNAL_USER_ACCESS_INTERNAL,
    Permission.DELEGATE_EXTERNAL_USER_ACCESS
}, policies = DeleteUserProfileAuthorizationPolicy.class)
public record DeleteUserProfileCommand(
        @NotNull UUID userEntraObjectId,
        @NotNull UUID userProfileId
) {
}
