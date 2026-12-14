package uk.gov.justice.laa.datauserapi.application.command.app;

import jakarta.validation.constraints.NotNull;
import lombok.Builder;
import uk.gov.justice.laa.datauserapi.application.command.policy.InternalActorOnlyPolicy;
import uk.gov.justice.laa.datauserapi.model.Permission;
import uk.gov.justice.laa.datauserapi.security.rbac.PolicyGuarded;
import uk.gov.justice.laa.datauserapi.security.rbac.RequiresPermission;

import java.util.UUID;

/**
 * Updates an app's metadata. {@code description} and {@code active} are optional: {@code null} leaves the
 * field unchanged, while an explicit {@code false} for {@code active} is applied.
 */
@Builder
@RequiresPermission(Permission.EDIT_LAA_APP_METADATA)
@PolicyGuarded(policies = InternalActorOnlyPolicy.class)
public record UpdateAppCommand(
        @NotNull UUID appId,
        String description,
        Boolean active
) {
}
