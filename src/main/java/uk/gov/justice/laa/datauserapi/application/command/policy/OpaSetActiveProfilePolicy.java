package uk.gov.justice.laa.datauserapi.application.command.policy;

import org.jspecify.annotations.NonNull;
import org.springframework.stereotype.Component;
import uk.gov.justice.laa.datauserapi.application.command.dto.SetActiveProfileContext;
import uk.gov.justice.laa.datauserapi.contracts.domain.UserType;
import uk.gov.justice.laa.datauserapi.dto.AuthenticatedEntraUser;
import uk.gov.justice.laa.datauserapi.dto.AuthenticatedUserProfile;
import uk.gov.justice.laa.datauserapi.security.opa.OpaAuthorizationClient;
import uk.gov.justice.laa.datauserapi.security.opa.setactiveprofile.SetActiveProfileOpaInput;
import uk.gov.justice.laa.datauserapi.security.rbac.AuthorizationPolicy;
import uk.gov.justice.laa.datauserapi.security.rbac.AuthorizationPolicyFeature;
import uk.gov.justice.laa.datauserapi.security.rbac.OpaReplacement;
import uk.gov.justice.laa.datauserapi.security.rbac.PolicyDecision;
import uk.gov.justice.laa.datauserapi.security.rbac.PolicyDenialReason;

import java.util.Objects;

/**
 * ABAC replacement for {@link SetActiveProfilePolicy}. Sends the actor's and target profile's
 * attributes to OPA, which applies the "set_active_profile" rules in
 * {@code opa/policies/authz/set_active_profile.rego} rather than hard-coded Java conditionals.
 */
@Component
@OpaReplacement
public class OpaSetActiveProfilePolicy implements AuthorizationPolicy<SetActiveProfileContext> {

    private final OpaAuthorizationClient opaAuthorizationClient;

    public OpaSetActiveProfilePolicy(OpaAuthorizationClient opaAuthorizationClient) {
        this.opaAuthorizationClient = opaAuthorizationClient;
    }

    @Override
    public AuthorizationPolicyFeature feature() {
        return AuthorizationPolicyFeature.OPA;
    }

    @Override
    public @NonNull PolicyDecision evaluate(SetActiveProfileContext context, AuthenticatedEntraUser actor) {
        return evaluateCurrentState(context, actor, isTokenActiveExternalProfile(actor), isMultiFirmUser(actor));
    }

    /**
     * Re-evaluates with freshly verified (e.g. under a row lock) actor state, rather than trusting
     * the token claims used by {@link #evaluate}.
     */
    public PolicyDecision evaluateCurrentState(SetActiveProfileContext context, AuthenticatedEntraUser actor,
            boolean activeExternalProfile, boolean multiFirmUser) {
        SetActiveProfileOpaInput input = new SetActiveProfileOpaInput(
                new SetActiveProfileOpaInput.Actor(userType(actor), activeExternalProfile, multiFirmUser),
                new SetActiveProfileOpaInput.Target(
                        context != null && context.profileExists(),
                        ownedByActor(context, actor),
                        visibleToActor(context, actor),
                        context == null || context.profileUserType() == null ? null : context.profileUserType().name()));

        return opaAuthorizationClient.setActiveProfileAllowed(input)
                ? PolicyDecision.allow()
                : PolicyDecision.deny(PolicyDenialReason.POLICY_DENIED);
    }

    private static boolean ownedByActor(SetActiveProfileContext context, AuthenticatedEntraUser actor) {
        return context != null && context.profileExists() && context.profileBelongsToRequestedUser()
                && context.ownerId() != null && actor != null && context.ownerId().equals(actor.id())
                && context.profileId() != null;
    }

    private static boolean visibleToActor(SetActiveProfileContext context, AuthenticatedEntraUser actor) {
        if (context == null || !context.profileExists() || actor == null || actor.userProfiles() == null) {
            return false;
        }
        return actor.userProfiles().stream()
                .anyMatch(profile -> profile != null && Objects.equals(profile.id(), context.profileId())
                        && profile.userType() == UserType.EXTERNAL);
    }

    private static boolean isTokenActiveExternalProfile(AuthenticatedEntraUser actor) {
        AuthenticatedUserProfile activeProfile = actor == null ? null : actor.activeProfile();
        return activeProfile != null && activeProfile.activeProfile() && activeProfile.userType() == UserType.EXTERNAL;
    }

    private static boolean isMultiFirmUser(AuthenticatedEntraUser actor) {
        return actor != null && actor.multiFirmUser();
    }

    private static String userType(AuthenticatedEntraUser actor) {
        AuthenticatedUserProfile activeProfile = actor == null ? null : actor.activeProfile();
        return activeProfile == null || activeProfile.userType() == null ? null : activeProfile.userType().name();
    }
}
