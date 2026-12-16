package uk.gov.justice.laa.datauserapi.application.command.policy;

import org.junit.jupiter.api.Test;
import uk.gov.justice.laa.datauserapi.application.command.dto.CreateUserProfileRoleAssignmentContext;
import uk.gov.justice.laa.datauserapi.dto.AuthenticatedAppRole;
import uk.gov.justice.laa.datauserapi.dto.AuthenticatedEntraUser;
import uk.gov.justice.laa.datauserapi.dto.AuthenticatedUserProfile;
import uk.gov.justice.laa.datauserapi.security.rbac.PolicyDecision;
import uk.gov.justice.laa.datauserapi.security.rbac.PolicyDenialReason;

import java.util.Map;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

class CreateUserProfileRoleAssignmentPolicyTest {

    private final CreateUserProfileRoleAssignmentPolicy policy = new CreateUserProfileRoleAssignmentPolicy();
    private final UUID requestedRoleId = UUID.randomUUID();
    private final UUID assigningRoleId = UUID.randomUUID();

    @Test
    void allowsWhenNoRequestedRoleIsRestricted() {
        assertThat(policy.evaluate(new CreateUserProfileRoleAssignmentContext(Map.of()), actor(Set.of())).granted())
                .isTrue();
    }

    @Test
    void allowsWhenActorHoldsAnEligibleAssigningRole() {
        var context = new CreateUserProfileRoleAssignmentContext(
                Map.of(requestedRoleId, Set.of(assigningRoleId, UUID.randomUUID())));

        assertThat(policy.evaluate(context, actor(Set.of(assigningRoleId))).granted()).isTrue();
    }

    @Test
    void deniesWhenActorHoldsNoEligibleAssigningRole() {
        var context = new CreateUserProfileRoleAssignmentContext(Map.of(requestedRoleId, Set.of(assigningRoleId)));

        assertDenied(policy.evaluate(context, actor(Set.of(UUID.randomUUID()))),
                PolicyDenialReason.ROLE_ASSIGNMENT_NOT_PERMITTED);
    }

    @Test
    void deniesRestrictedRoleWithNoEligibleAssigners() {
        var context = new CreateUserProfileRoleAssignmentContext(Map.of(requestedRoleId, Set.of()));

        assertDenied(policy.evaluate(context, actor(Set.of(assigningRoleId))),
                PolicyDenialReason.ROLE_ASSIGNMENT_NOT_PERMITTED);
    }

    @Test
    void deniesWhenAnyRestrictedRoleIsNotCovered() {
        UUID otherRole = UUID.randomUUID();
        var context = new CreateUserProfileRoleAssignmentContext(
                Map.of(requestedRoleId, Set.of(assigningRoleId), otherRole, Set.of(UUID.randomUUID())));

        assertDenied(policy.evaluate(context, actor(Set.of(assigningRoleId))),
                PolicyDenialReason.ROLE_ASSIGNMENT_NOT_PERMITTED);
    }

    @Test
    void failsClosedForMissingInputsOrActiveProfile() {
        assertDenied(policy.evaluate(null, actor(Set.of())), PolicyDenialReason.ROLE_ASSIGNMENT_FACTS_MISSING);
        assertDenied(policy.evaluate(new CreateUserProfileRoleAssignmentContext(null), actor(Set.of())),
                PolicyDenialReason.ROLE_ASSIGNMENT_FACTS_MISSING);
        assertDenied(policy.evaluate(new CreateUserProfileRoleAssignmentContext(Map.of()), null),
                PolicyDenialReason.ROLE_ASSIGNMENT_FACTS_MISSING);
        assertDenied(policy.evaluate(
                new CreateUserProfileRoleAssignmentContext(Map.of(requestedRoleId, Set.of(assigningRoleId))),
                AuthenticatedEntraUser.builder().entraOid("actor").build()),
                PolicyDenialReason.ROLE_ASSIGNMENT_NOT_PERMITTED);
    }

    private static void assertDenied(PolicyDecision decision, PolicyDenialReason reason) {
        assertThat(decision.granted()).isFalse();
        assertThat(decision.reason()).isEqualTo(reason);
    }

    private static AuthenticatedEntraUser actor(Set<UUID> roleIds) {
        Set<AuthenticatedAppRole> roles = new java.util.HashSet<>();
        roleIds.forEach(id -> roles.add(new AuthenticatedAppRole(id, "role", 0, "role",
                false, null, null, "role", false, null, Set.of())));
        AuthenticatedUserProfile profile = AuthenticatedUserProfile.builder()
                .activeProfile(true).appRoles(roles).build();
        return AuthenticatedEntraUser.builder().entraOid("actor").activeProfile(profile).build();
    }
}
