package uk.gov.justice.laa.datauserapi.application.command.policy;

import org.jspecify.annotations.NonNull;
import org.springframework.stereotype.Component;
import uk.gov.justice.laa.datauserapi.application.command.dto.RoleManagementAuthorizationContext;
import uk.gov.justice.laa.datauserapi.application.command.userprofile.AssignAppRolesCommand;
import uk.gov.justice.laa.datauserapi.application.command.userprofile.RemoveAppRolesCommand;
import uk.gov.justice.laa.datauserapi.application.command.userprofile.RoleManagementOperation;
import uk.gov.justice.laa.datauserapi.application.command.userprofile.UpdateAppRolesCommand;
import uk.gov.justice.laa.datauserapi.dto.AuthenticatedEntraUser;
import uk.gov.justice.laa.datauserapi.dto.AuthenticatedUserProfile;
import uk.gov.justice.laa.datauserapi.model.Permission;
import uk.gov.justice.laa.datauserapi.contracts.domain.UserType;
import uk.gov.justice.laa.datauserapi.security.rbac.ActorPermissions;
import uk.gov.justice.laa.datauserapi.security.rbac.AuthorizationPolicy;
import uk.gov.justice.laa.datauserapi.security.rbac.InvalidAuthorizationConfigurationException;
import uk.gov.justice.laa.datauserapi.security.rbac.PolicyDecision;
import uk.gov.justice.laa.datauserapi.security.rbac.PolicyDenialReason;
import uk.gov.justice.laa.datauserapi.security.rbac.ProfileVisibility;
import java.util.Set;
import java.util.UUID;

@Component
public class RoleManagementPermissionPolicy implements AuthorizationPolicy<RoleManagementAuthorizationContext> {
    @Override
    public @NonNull PolicyDecision evaluate(RoleManagementAuthorizationContext context, AuthenticatedEntraUser actor) {
        if (context == null || actor == null) {
            return PolicyDecision.deny(PolicyDenialReason.POLICY_DENIED);
        }
        if (!context.targetFound()) {
            return PolicyDecision.deny(PolicyDenialReason.POLICY_DENIED);
        }
        AuthenticatedUserProfile activeProfile = actor.activeProfile();
        if (activeProfile == null || !activeProfile.activeProfile() || activeProfile.userType() == null) {
            return PolicyDecision.deny(PolicyDenialReason.POLICY_DENIED);
        }
        if (activeProfile.userType() != UserType.INTERNAL
                && (activeProfile.firmId() == null || context.targetFirmId() == null
                    || !activeProfile.firmId().equals(context.targetFirmId()))) {
            return PolicyDecision.deny(PolicyDenialReason.POLICY_DENIED);
        }
        if (context.requireProfileVisibility()
                && !ProfileVisibility.isVisible(actor, context.targetProfileId(),
                        context.targetUserType(), context.targetFirmId())) {
            return PolicyDecision.deny(PolicyDenialReason.TARGET_PROFILE_NOT_VISIBLE);
        }
        boolean permitted = ActorPermissions.of(actor).containsAll(context.requiredPermissions());
        return permitted ? PolicyDecision.allow() : PolicyDecision.deny(PolicyDenialReason.POLICY_DENIED);
    }

    public Set<Permission> requiredPermissionsForIds(
            UserType targetType, Set<UUID> currentIds, Set<UUID> updatedIds) {
        if (targetType == null || currentIds == null || updatedIds == null) {
            throw new InvalidAuthorizationConfigurationException("Role management authorization facts are incomplete");
        }
        boolean added = !currentIds.containsAll(updatedIds);
        boolean removed = !updatedIds.containsAll(currentIds);
        Set<Permission> required = new java.util.HashSet<>();
        if (added) {
            required.add(targetType == UserType.INTERNAL
                    ? Permission.ASSIGN_INTERNAL_USER_ROLES : Permission.ASSIGN_EXTERNAL_USER_ROLES);
        }
        if (removed) {
            required.add(targetType == UserType.INTERNAL
                    ? Permission.REMOVE_INTERNAL_USER_ROLES : Permission.REMOVE_EXTERNAL_USER_ROLES);
        }
        return Set.copyOf(required);
    }

    public Set<Permission> requiredPermissions(RoleManagementOperation operation,
            UserType targetType, Set<UUID> currentIds, Set<UUID> updatedIds) {
        if (targetType == null || currentIds == null || updatedIds == null) {
            throw new InvalidAuthorizationConfigurationException("Role management authorization facts are incomplete");
        }
        if (operation instanceof AssignAppRolesCommand) {
            return Set.of(targetType == UserType.INTERNAL
                    ? Permission.ASSIGN_INTERNAL_USER_ROLES : Permission.ASSIGN_EXTERNAL_USER_ROLES);
        }
        if (operation instanceof RemoveAppRolesCommand) {
            return Set.of(targetType == UserType.INTERNAL
                    ? Permission.REMOVE_INTERNAL_USER_ROLES : Permission.REMOVE_EXTERNAL_USER_ROLES);
        }
        if (operation instanceof UpdateAppRolesCommand) {
            return requiredPermissionsForIds(targetType, currentIds, updatedIds);
        }
        throw new InvalidAuthorizationConfigurationException("Unsupported role management operation");
    }
}
