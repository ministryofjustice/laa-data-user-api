package uk.gov.justice.laa.datauserapi.contracts.request;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.util.Set;
import java.util.UUID;

/**
 * Replaces the complete set of roles allowed to assign {@code assignableRoleId}. {@code assigningRoleIds} is the
 * full replacement set; a {@code null} or empty value clears all restrictions for the assignable role.
 */
public record UpdateRoleAssignmentRestrictionsRequest(
        @NotNull UUID assignableRoleId,
        @Size(max = 100) Set<@NotNull UUID> assigningRoleIds
) {}
