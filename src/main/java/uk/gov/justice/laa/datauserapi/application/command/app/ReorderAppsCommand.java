package uk.gov.justice.laa.datauserapi.application.command.app;

import lombok.Builder;
import uk.gov.justice.laa.datauserapi.application.command.model.AppOrdinal;
import uk.gov.justice.laa.datauserapi.application.command.policy.InternalActorOnlyPolicy;
import uk.gov.justice.laa.datauserapi.model.Permission;
import uk.gov.justice.laa.datauserapi.security.rbac.PolicyGuarded;
import uk.gov.justice.laa.datauserapi.security.rbac.RequiresPermission;

import java.util.List;

/**
 * Reorders apps in the catalogue. A full or partial list of app/ordinal pairs may be supplied; apps omitted
 * from a partial request keep their existing ordinals. An empty list is a no-op.
 */
@Builder
@RequiresPermission(Permission.EDIT_LAA_APP_METADATA)
@PolicyGuarded(policies = InternalActorOnlyPolicy.class)
public record ReorderAppsCommand(
        List<AppOrdinal> appOrdinals
) {
}
