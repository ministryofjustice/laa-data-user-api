package uk.gov.justice.laa.datauserapi.application.command.policy;

import org.jspecify.annotations.NonNull;
import org.springframework.stereotype.Component;
import uk.gov.justice.laa.datauserapi.application.command.userprofile.CreateUserProfileCommand;
import uk.gov.justice.laa.datauserapi.contracts.domain.UserType;
import uk.gov.justice.laa.datauserapi.dto.AuthenticatedEntraUser;
import uk.gov.justice.laa.datauserapi.dto.AuthenticatedUserProfile;
import uk.gov.justice.laa.datauserapi.model.Permission;
import uk.gov.justice.laa.datauserapi.security.rbac.AuthorizationPolicy;
import uk.gov.justice.laa.datauserapi.security.rbac.PolicyDecision;
import uk.gov.justice.laa.datauserapi.security.rbac.PolicyDenialReason;

import java.util.Objects;

@Component
public class CreateUserProfileAuthorizationPolicy implements AuthorizationPolicy<CreateUserProfileCommand> {

    @Override
    public @NonNull PolicyDecision evaluate(CreateUserProfileCommand command, AuthenticatedEntraUser actor) {
        if (command == null || actor == null) {
            return PolicyDecision.deny(PolicyDenialReason.INVALID_REQUEST);
        }
        if (command.userEntraObjectId() == null || command.firmId() == null) {
            return PolicyDecision.deny(PolicyDenialReason.TARGET_USER_OR_FIRM_MISSING);
        }

        AuthenticatedUserProfile profile = actor.activeProfile();
        if (profile == null || !profile.activeProfile()) {
            return PolicyDecision.deny(PolicyDenialReason.ACTOR_NO_ACTIVE_PROFILE);
        }

        boolean hasInternalDelegation = hasPermission(profile, Permission.DELEGATE_EXTERNAL_USER_ACCESS_INTERNAL);
        if (profile.userType() == UserType.INTERNAL && hasInternalDelegation) {
            return PolicyDecision.allow();
        }
        boolean hasExternalDelegation = hasPermission(profile, Permission.DELEGATE_EXTERNAL_USER_ACCESS);
        if (profile.userType() == UserType.EXTERNAL && hasExternalDelegation) {
            return Objects.equals(profile.firmId(), command.firmId())
                    ? PolicyDecision.allow()
                    : PolicyDecision.deny(PolicyDenialReason.TARGET_FIRM_OUTSIDE_ACTOR_FIRM);
        }
        return PolicyDecision.deny(PolicyDenialReason.ACTOR_NOT_AUTHORISED_TO_CREATE_PROFILE);
    }

    private boolean hasPermission(AuthenticatedUserProfile profile, Permission permission) {
        return profile.appRoles() != null && profile.appRoles().stream()
                .filter(Objects::nonNull)
                .anyMatch(role -> role.permissions() != null && role.permissions().contains(permission));
    }
}
