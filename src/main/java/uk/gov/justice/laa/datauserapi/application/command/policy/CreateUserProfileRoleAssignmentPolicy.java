package uk.gov.justice.laa.datauserapi.application.command.policy;

import org.jspecify.annotations.NonNull;
import org.springframework.stereotype.Component;
import uk.gov.justice.laa.datauserapi.application.command.dto.CreateUserProfileRoleAssignmentContext;
import uk.gov.justice.laa.datauserapi.dto.AuthenticatedAppRole;
import uk.gov.justice.laa.datauserapi.dto.AuthenticatedEntraUser;
import uk.gov.justice.laa.datauserapi.dto.AuthenticatedUserProfile;
import uk.gov.justice.laa.datauserapi.security.rbac.AuthorizationPolicy;
import uk.gov.justice.laa.datauserapi.security.rbac.PolicyDecision;
import uk.gov.justice.laa.datauserapi.security.rbac.PolicyDenialReason;

import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

/** The actor must hold one of the eligible assigning roles for every restricted role being assigned. */
@Component
public class CreateUserProfileRoleAssignmentPolicy
        implements AuthorizationPolicy<CreateUserProfileRoleAssignmentContext> {

    @Override
    public @NonNull PolicyDecision evaluate(CreateUserProfileRoleAssignmentContext context,
                                            AuthenticatedEntraUser actor) {
        if (context == null || context.eligibleAssigningRoleIdsByRoleId() == null || actor == null) {
            return PolicyDecision.deny(PolicyDenialReason.ROLE_ASSIGNMENT_FACTS_MISSING);
        }
        Set<UUID> actorRoleIds = actorRoleIds(actor);
        boolean permitted = context.eligibleAssigningRoleIdsByRoleId().values().stream()
                .allMatch(assigningRoleIds -> assigningRoleIds != null
                        && assigningRoleIds.stream().anyMatch(actorRoleIds::contains));
        return permitted
                ? PolicyDecision.allow()
                : PolicyDecision.deny(PolicyDenialReason.ROLE_ASSIGNMENT_NOT_PERMITTED);
    }

    private static Set<UUID> actorRoleIds(AuthenticatedEntraUser actor) {
        AuthenticatedUserProfile profile = actor.activeProfile();
        if (profile == null || profile.appRoles() == null) {
            return Set.of();
        }
        return profile.appRoles().stream()
                .filter(Objects::nonNull)
                .map(AuthenticatedAppRole::id)
                .filter(Objects::nonNull)
                .collect(Collectors.toSet());
    }
}
