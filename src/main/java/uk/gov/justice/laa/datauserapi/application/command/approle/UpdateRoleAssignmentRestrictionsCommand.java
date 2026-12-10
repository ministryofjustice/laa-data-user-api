package uk.gov.justice.laa.datauserapi.application.command.approle;

import lombok.Builder;
import uk.gov.justice.laa.datauserapi.model.Permission;
import uk.gov.justice.laa.datauserapi.security.rbac.RequiresPermission;

import jakarta.validation.constraints.NotNull;

import java.util.Set;
import java.util.UUID;

/**
 * Replaces the complete set of roles allowed to assign {@code assignableRoleId}. {@code assigningRoleIds} is the
 * full replacement set; an empty set clears all restrictions for the assignable role.
 */
@Builder
@RequiresPermission(Permission.EDIT_LAA_APP_ROLE_ASSIGN_RESTRICTIONS)
public record UpdateRoleAssignmentRestrictionsCommand(
        @NotNull UUID assignableRoleId,
        @NotNull Set<UUID> assigningRoleIds
) {}
