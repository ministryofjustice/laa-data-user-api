package uk.gov.justice.laa.datauserapi.application.command.service;

import org.springframework.stereotype.Component;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import uk.gov.justice.laa.datauserapi.application.command.dto.RoleManagementAuthorizationContext;
import uk.gov.justice.laa.datauserapi.application.command.policy.RoleManagementPermissionPolicy;
import uk.gov.justice.laa.datauserapi.application.command.shared.repository.UserProfileCommandRepository;
import uk.gov.justice.laa.datauserapi.application.command.userprofile.AssignAppRolesCommand;
import uk.gov.justice.laa.datauserapi.application.command.userprofile.RemoveAppRolesCommand;
import uk.gov.justice.laa.datauserapi.application.command.userprofile.RoleManagementOperation;
import uk.gov.justice.laa.datauserapi.application.command.userprofile.UpdateAppRolesCommand;
import uk.gov.justice.laa.datauserapi.entity.AppRole;
import uk.gov.justice.laa.datauserapi.exception.UserProfileNotFoundException;
import uk.gov.justice.laa.datauserapi.security.rbac.AuthorizationPolicy;
import uk.gov.justice.laa.datauserapi.security.rbac.AuthorizationPolicyInputResolver;
import uk.gov.justice.laa.datauserapi.security.rbac.InvalidAuthorizationConfigurationException;

@Component
public class RoleManagementPolicyInputResolver
        implements AuthorizationPolicyInputResolver<RoleManagementOperation, RoleManagementAuthorizationContext> {
    private final UserProfileCommandRepository profileRepository;
    private final RoleManagementPermissionPolicy permissionPolicy;

    public RoleManagementPolicyInputResolver(
            UserProfileCommandRepository profileRepository,
            RoleManagementPermissionPolicy permissionPolicy) {
        this.profileRepository = profileRepository;
        this.permissionPolicy = permissionPolicy;
    }

    @Override
    public Class<? extends AuthorizationPolicy<RoleManagementAuthorizationContext>> policyType() {
        return RoleManagementPermissionPolicy.class;
    }

    @Override
    public Class<RoleManagementOperation> messageType() {
        return RoleManagementOperation.class;
    }

    @Override
    public RoleManagementAuthorizationContext resolve(RoleManagementOperation command) {
        var profile = profileRepository.findRoleManagementProfile(command.targetUserProfileId())
                .orElseThrow(() -> new UserProfileNotFoundException(command.targetUserProfileId()));
        Set<AppRole> currentRoles = profile.getAppRoles() == null ? Set.of() : profile.getAppRoles();
        Set<UUID> currentIds = currentRoles.stream().map(AppRole::getId).collect(Collectors.toSet());
        Set<UUID> updatedIds = new HashSet<>(currentIds);
        if (command instanceof AssignAppRolesCommand assign) {
            updatedIds.addAll(nullSafe(assign.appRoleIds()));
        } else if (command instanceof RemoveAppRolesCommand remove) {
            Set<UUID> appIds = nullSafe(remove.appIds());
            Set<UUID> roleIds = nullSafe(remove.appRoleIds());
            currentRoles.stream()
                    .filter(role -> appIds.contains(role.getApp().getId()) || roleIds.contains(role.getId()))
                    .map(AppRole::getId)
                    .forEach(updatedIds::remove);
        } else if (command instanceof UpdateAppRolesCommand update) {
            Map<UUID, Set<UUID>> rolesByApp = update.appRoleIdsByApp() == null ? Map.of()
                    : update.appRoleIdsByApp();
            currentRoles.stream().filter(role -> rolesByApp.containsKey(role.getApp().getId()))
                    .map(AppRole::getId).forEach(updatedIds::remove);
            rolesByApp.values().stream().filter(java.util.Objects::nonNull)
                    .flatMap(Set::stream).forEach(updatedIds::add);
        } else {
            throw new InvalidAuthorizationConfigurationException("Unsupported role management operation");
        }
        return new RoleManagementAuthorizationContext(true, profile.getId(), profile.getUserType(),
                profile.getFirm() == null ? null : profile.getFirm().getId(),
                permissionPolicy.requiredPermissions(command, profile.getUserType(), currentIds, updatedIds),
                command instanceof UpdateAppRolesCommand && currentIds.equals(updatedIds));
    }

    private Set<UUID> nullSafe(Set<UUID> values) {
        return values == null ? Set.of() : values;
    }
}
