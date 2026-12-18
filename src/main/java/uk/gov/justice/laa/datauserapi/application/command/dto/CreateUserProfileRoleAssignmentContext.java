package uk.gov.justice.laa.datauserapi.application.command.dto;

import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * Trusted facts for the role-assignment decision. Only requested roles that are restricted appear as keys; the
 * value holds the assigning roles in enabled apps, so a restricted role with no eligible assigner maps to an
 * empty set and is never treated as unrestricted.
 */
public record CreateUserProfileRoleAssignmentContext(Map<UUID, Set<UUID>> eligibleAssigningRoleIdsByRoleId) {
}
