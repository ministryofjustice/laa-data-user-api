package uk.gov.justice.laa.datauserapi.application.command.service;

import java.util.Arrays;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import org.springframework.stereotype.Service;
import uk.gov.justice.laa.datauserapi.application.command.shared.repository.AppCommandRepository;
import uk.gov.justice.laa.datauserapi.application.command.shared.repository.AppRoleCommandRepository;
import uk.gov.justice.laa.datauserapi.application.command.shared.repository.RoleAssignmentCommandRepository;
import uk.gov.justice.laa.datauserapi.contracts.domain.FirmType;
import uk.gov.justice.laa.datauserapi.contracts.domain.UserType;
import uk.gov.justice.laa.datauserapi.dto.AuthenticatedEntraUser;
import uk.gov.justice.laa.datauserapi.entity.AppRole;
import uk.gov.justice.laa.datauserapi.entity.UserProfile;
import uk.gov.justice.laa.datauserapi.exception.RoleManagementValidationException;

@Service
public class AppRoleMutationValidator {
    private final AppRoleCommandRepository roleRepository;
    private final AppCommandRepository appRepository;
    private final RoleAssignmentCommandRepository assignmentRepository;

    public AppRoleMutationValidator(AppRoleCommandRepository roleRepository,
                                    AppCommandRepository appRepository,
                                    RoleAssignmentCommandRepository assignmentRepository) {
        this.roleRepository = roleRepository;
        this.appRepository = appRepository;
        this.assignmentRepository = assignmentRepository;
    }

    public Set<AppRole> loadRoles(Set<UUID> ids) {
        if (ids.isEmpty()) {
            return Set.of();
        }
        Set<AppRole> roles = Set.copyOf(roleRepository.findEnabledRoles(ids));
        if (roles.size() != ids.size()) {
            throw new RoleManagementValidationException();
        }
        return roles;
    }

    public void validateEnabledApps(Set<UUID> ids) {
        if (!ids.isEmpty() && appRepository.findEnabledApps(ids).size() != ids.size()) {
            throw new RoleManagementValidationException();
        }
    }

    public void validateExistingApps(Set<UUID> ids) {
        if (!ids.isEmpty() && appRepository.findAllById(ids).size() != ids.size()) {
            throw new RoleManagementValidationException();
        }
    }

    public void validateExistingRoles(Set<UUID> ids) {
        if (!ids.isEmpty() && roleRepository.findAllById(ids).size() != ids.size()) {
            throw new RoleManagementValidationException();
        }
    }

    public void validateRolesBelongToRequestedApps(Map<UUID, Set<UUID>> rolesByApp, Set<AppRole> roles) {
        Map<UUID, AppRole> rolesById = roles.stream()
                .collect(Collectors.toMap(AppRole::getId, role -> role));
        boolean invalid = rolesByApp.entrySet().stream()
                .anyMatch(entry -> entry.getValue().stream().anyMatch(roleId ->
                        !entry.getKey().equals(rolesById.get(roleId).getApp().getId())));
        if (invalid) {
            throw new RoleManagementValidationException();
        }
    }

    public void validateTargetRestrictions(UserProfile profile, Set<AppRole> roles) {
        UserType userType = profile.getUserType();
        FirmType firmType = profile.getFirm() == null ? null : profile.getFirm().getType();
        boolean invalid = roles.stream().anyMatch(role ->
                !permits(role.getUserTypeRestriction(), userType)
                        || !permits(role.getFirmTypeRestriction(), firmType));
        if (invalid) {
            throw new RoleManagementValidationException();
        }
    }

    public void validateAssignmentRestrictions(AuthenticatedEntraUser actor, Set<AppRole> addedRoles) {
        if (addedRoles.isEmpty()) {
            return;
        }
        Set<UUID> addedRoleIds = addedRoles.stream().map(AppRole::getId).collect(Collectors.toSet());
        Set<UUID> assigningRoleIds = actor.activeProfile() == null || actor.activeProfile().appRoles() == null
                ? Set.of()
                : actor.activeProfile().appRoles().stream()
                        .map(role -> role.id())
                        .collect(Collectors.toSet());
        Set<UUID> allowed = assigningRoleIds.isEmpty() ? Set.of()
                : assignmentRepository.findRoleIdsAllowedForAssignment(addedRoleIds, assigningRoleIds);
        Set<UUID> restricted = assignmentRepository.findRoleIdsWithAssignmentRestrictions(addedRoleIds);
        boolean denied = addedRoles.stream().anyMatch(role -> role.isAuthzRole()
                ? !allowed.contains(role.getId())
                : restricted.contains(role.getId()) && !allowed.contains(role.getId()));
        if (denied) {
            throw new RoleManagementValidationException();
        }
    }

    private boolean permits(UserType[] restriction, UserType userType) {
        return restriction == null || restriction.length == 0 || Arrays.asList(restriction).contains(userType);
    }

    private boolean permits(FirmType[] restriction, FirmType firmType) {
        return restriction == null || firmType != null && Arrays.asList(restriction).contains(firmType);
    }
}
