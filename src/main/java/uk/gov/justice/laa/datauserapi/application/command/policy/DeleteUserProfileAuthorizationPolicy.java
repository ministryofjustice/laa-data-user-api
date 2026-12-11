package uk.gov.justice.laa.datauserapi.application.command.policy;

import org.jspecify.annotations.NonNull;
import org.springframework.stereotype.Component;
import uk.gov.justice.laa.datauserapi.application.command.dto.DeleteUserProfileAuthorizationContext;
import uk.gov.justice.laa.datauserapi.contracts.domain.UserType;
import uk.gov.justice.laa.datauserapi.dto.AuthenticatedEntraUser;
import uk.gov.justice.laa.datauserapi.dto.AuthenticatedUserProfile;
import uk.gov.justice.laa.datauserapi.model.Permission;
import uk.gov.justice.laa.datauserapi.security.rbac.AuthorizationPolicy;
import uk.gov.justice.laa.datauserapi.security.rbac.PolicyDecision;
import uk.gov.justice.laa.datauserapi.security.rbac.PolicyDenialReason;

import java.util.Objects;

@Component
public class DeleteUserProfileAuthorizationPolicy implements AuthorizationPolicy<DeleteUserProfileAuthorizationContext> {

    @Override
    public @NonNull PolicyDecision evaluate(DeleteUserProfileAuthorizationContext context, AuthenticatedEntraUser actor) {
        if (context == null || !context.profileExists() || !context.belongsToRequestedUser()) {
            return PolicyDecision.deny(PolicyDenialReason.TARGET_PROFILE_NOT_VISIBLE);
        }
        if (context.profileType() != UserType.EXTERNAL || context.firmId() == null) {
            return PolicyDecision.deny(PolicyDenialReason.TARGET_PROFILE_NOT_VISIBLE);
        }
        AuthenticatedUserProfile profile = actor == null ? null : actor.activeProfile();
        if (profile == null || !profile.activeProfile()) {
            return PolicyDecision.deny(PolicyDenialReason.ACTOR_NO_ACTIVE_PROFILE);
        }
        if (profile.userType() == UserType.INTERNAL
                && hasPermission(profile, Permission.DELEGATE_EXTERNAL_USER_ACCESS_INTERNAL)) {
            return PolicyDecision.allow();
        }
        if (profile.userType() == UserType.EXTERNAL
                && hasPermission(profile, Permission.DELEGATE_EXTERNAL_USER_ACCESS)) {
            return Objects.equals(profile.firmId(), context.firmId())
                    ? PolicyDecision.allow()
                    : PolicyDecision.deny(PolicyDenialReason.TARGET_PROFILE_OUTSIDE_ACTOR_FIRM);
        }
        return PolicyDecision.deny(PolicyDenialReason.POLICY_DENIED);
    }

    private boolean hasPermission(AuthenticatedUserProfile profile, Permission permission) {
        return profile.appRoles() != null && profile.appRoles().stream()
                .filter(Objects::nonNull)
                .anyMatch(role -> role.permissions() != null && role.permissions().contains(permission));
    }
}
