package uk.gov.justice.laa.datauserapi.application.command.service;

import static net.logstash.logback.argument.StructuredArguments.kv;

import jakarta.persistence.EntityManager;
import jakarta.persistence.LockModeType;
import java.time.LocalDateTime;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;
import lombok.extern.slf4j.Slf4j;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import uk.gov.justice.laa.datauserapi.application.command.dto.RoleMutationOutcome;
import uk.gov.justice.laa.datauserapi.application.command.dto.CcmsRoleChangeRequest;
import uk.gov.justice.laa.datauserapi.application.command.dto.RoleManagementAuthorizationContext;
import uk.gov.justice.laa.datauserapi.application.command.mapper.AppRoleMutationMapper;
import uk.gov.justice.laa.datauserapi.application.command.policy.RoleManagementPermissionPolicy;
import uk.gov.justice.laa.datauserapi.application.command.shared.repository.EntraUserCommandRepository;
import uk.gov.justice.laa.datauserapi.application.command.shared.repository.UserProfileCommandRepository;
import uk.gov.justice.laa.datauserapi.application.command.userprofile.AssignAppRolesCommand;
import uk.gov.justice.laa.datauserapi.application.command.userprofile.RoleManagementOperation;
import uk.gov.justice.laa.datauserapi.application.command.userprofile.RemoveAppRolesCommand;
import uk.gov.justice.laa.datauserapi.application.command.userprofile.UpdateAppRolesCommand;
import uk.gov.justice.laa.datauserapi.contracts.response.UpdateAppRolesResult;
import uk.gov.justice.laa.datauserapi.dto.AuthenticatedEntraUser;
import uk.gov.justice.laa.datauserapi.entity.AppRole;
import uk.gov.justice.laa.datauserapi.entity.EntraUser;
import uk.gov.justice.laa.datauserapi.entity.UserProfile;
import uk.gov.justice.laa.datauserapi.exception.RoleManagementValidationException;
import uk.gov.justice.laa.datauserapi.exception.RoleManagementOwnershipChangedException;
import uk.gov.justice.laa.datauserapi.exception.UserProfileNotFoundException;
import uk.gov.justice.laa.datauserapi.model.Permission;

@Slf4j
@Service
public class AppRoleMutationService {
    private final EntraUserCommandRepository entraUserRepository;
    private final UserProfileCommandRepository profileRepository;
    private final AppRoleMutationValidator validator;
    private final TechServicesRoleGroupUpdater roleGroupUpdater;
    private final AppRoleMutationMapper mapper;
    private final RoleManagementPermissionPolicy permissionPolicy;
    private final EntityManager entityManager;

    public AppRoleMutationService(
            EntraUserCommandRepository entraUserRepository,
            UserProfileCommandRepository profileRepository,
            AppRoleMutationValidator validator,
            TechServicesRoleGroupUpdater roleGroupUpdater,
            AppRoleMutationMapper mapper,
            RoleManagementPermissionPolicy permissionPolicy,
            EntityManager entityManager) {
        this.entraUserRepository = entraUserRepository;
        this.profileRepository = profileRepository;
        this.validator = validator;
        this.roleGroupUpdater = roleGroupUpdater;
        this.mapper = mapper;
        this.permissionPolicy = permissionPolicy;
        this.entityManager = entityManager;
    }

    @Transactional
    public RoleMutationOutcome assign(AssignAppRolesCommand command, AuthenticatedEntraUser actor) {
        return mutate(command, actor, profile -> {
            Set<AppRole> roles = validator.loadRoles(command.appRoleIds());
            validator.validateTargetRestrictions(profile, roles);
            validator.validateAssignmentRestrictions(actor, roles);
            Set<AppRole> updated = currentRoles(profile);
            updated.addAll(roles);
            return updated;
        });
    }

    @Transactional
    public RoleMutationOutcome remove(RemoveAppRolesCommand command, AuthenticatedEntraUser actor) {
        return mutate(command, actor, profile -> {
            validator.validateExistingApps(command.appIds() == null ? Set.of() : command.appIds());
            if (command.appRoleIds() != null) {
                validator.validateExistingRoles(command.appRoleIds());
            }
            Set<AppRole> updated = currentRoles(profile);
            Set<UUID> currentRoleIds = updated.stream().map(AppRole::getId).collect(Collectors.toSet());
            if (command.appRoleIds() != null
                    && !currentRoleIds.containsAll(command.appRoleIds())) {
                throw new RoleManagementValidationException();
            }
            updated.removeIf(role -> (command.appIds() != null && command.appIds().contains(role.getApp().getId()))
                    || (command.appRoleIds() != null && command.appRoleIds().contains(role.getId())));
            return updated;
        });
    }

    @Transactional
    public RoleMutationOutcome update(UpdateAppRolesCommand command, AuthenticatedEntraUser actor) {
        return mutate(command, actor, profile -> {
            Set<UUID> appIds = command.appRoleIdsByApp().keySet();
            validator.validateEnabledApps(appIds);
            Set<UUID> requestedIds = command.appRoleIdsByApp().values().stream()
                    .flatMap(Set::stream).collect(Collectors.toSet());
            Set<AppRole> requestedRoles = validator.loadRoles(requestedIds);
            validator.validateRolesBelongToRequestedApps(command.appRoleIdsByApp(), requestedRoles);
            validator.validateTargetRestrictions(profile, requestedRoles);
            Set<UUID> currentIds = currentRoles(profile).stream().map(AppRole::getId).collect(Collectors.toSet());
            Set<AppRole> addedRoles = requestedRoles.stream()
                    .filter(role -> !currentIds.contains(role.getId())).collect(Collectors.toSet());
            validator.validateAssignmentRestrictions(actor, addedRoles);
            Map<UUID, Set<AppRole>> requestedByApp = requestedRoles.stream()
                    .collect(Collectors.groupingBy(role -> role.getApp().getId(), Collectors.toSet()));
            Set<AppRole> updated = currentRoles(profile);
            updated.removeIf(role -> appIds.contains(role.getApp().getId()));
            updated.addAll(requestedByApp.values().stream().flatMap(Set::stream).toList());
            return updated;
        });
    }

    private RoleMutationOutcome mutate(RoleManagementOperation command, AuthenticatedEntraUser actor,
            Function<UserProfile, Set<AppRole>> update) {
        UUID profileId = command.targetUserProfileId();
        UUID accountId = profileRepository.findRoleManagementAccountId(profileId)
                .orElseThrow(() -> new UserProfileNotFoundException(profileId));
        EntraUser account = entraUserRepository.findByIdForUpdate(accountId)
                .orElseThrow(() -> new UserProfileNotFoundException(profileId));
        entityManager.refresh(account, LockModeType.PESSIMISTIC_WRITE);
        UserProfile profile = profileRepository.findByIdForUpdate(profileId)
                .orElseThrow(() -> new UserProfileNotFoundException(profileId));
        entityManager.refresh(profile, LockModeType.PESSIMISTIC_WRITE);
        if (!accountId.equals(profile.getEntraUser().getId())) {
            throw new RoleManagementOwnershipChangedException(profileId);
        }
        Set<AppRole> existingRoles = currentRoles(profile);
        Set<AppRole> updatedRoles = update.apply(profile);

        Set<UUID> existingRoleIds = existingRoles.stream().map(AppRole::getId).collect(Collectors.toSet());
        Set<UUID> updatedRoleIds = updatedRoles.stream().map(AppRole::getId).collect(Collectors.toSet());
        Set<Permission> requiredPermissions = permissionPolicy.requiredPermissions(
                command, profile.getUserType(), existingRoleIds, updatedRoleIds);
        if (!permissionPolicy.evaluate(new RoleManagementAuthorizationContext(true, profileId, profile.getUserType(),
                profile.getFirm() == null ? null : profile.getFirm().getId(),
                requiredPermissions, command instanceof UpdateAppRolesCommand && existingRoleIds.equals(updatedRoleIds)),
                actor).granted()) {
            throw new AccessDeniedException("The actor is not authorised to manage these profile roles.");
        }
        if (existingRoles.equals(updatedRoles)) {
            return new RoleMutationOutcome(result(existingRoles, "No role changes were required."), null);
        }

        final Set<UUID> changedApps = changedLegacyApplications(existingRoles, updatedRoles);
        final boolean previouslySynchronised = profile.isLastCcmsSyncSuccessful();
        roleGroupUpdater.updateForRoleChange(profile.getEntraUser(), profileId, updatedRoles);

        profile.setAppRoles(updatedRoles);
        profile.setLastModified(LocalDateTime.now());
        profile.setLastModifiedBy(String.valueOf(actor.id()));
        if (!changedApps.isEmpty()) {
            profile.setLastCcmsSyncSuccessful(false);
        }
        profileRepository.saveAndFlush(profile);
        CcmsRoleChangeRequest ccmsRequest = changedApps.isEmpty() ? null : new CcmsRoleChangeRequest(
                profileId, changedApps, profileRepository.findRoleMutationVersion(profileId), previouslySynchronised);
        log.info("Updated user profile application roles",
                kv("userProfileId", profileId), kv("actorEntraOid", actor.entraOid()),
                kv("assignedRoleCount", updatedRoles.size()),
                kv("ccmsSyncRequired", !changedApps.isEmpty()));
        return new RoleMutationOutcome(result(updatedRoles, "Application roles updated."), ccmsRequest);
    }

    private Set<UUID> changedLegacyApplications(Set<AppRole> before, Set<AppRole> after) {
        Map<UUID, Set<UUID>> oldRoles = legacyRolesByApp(before);
        Map<UUID, Set<UUID>> newRoles = legacyRolesByApp(after);
        Set<UUID> changed = new HashSet<>(oldRoles.keySet());
        changed.addAll(newRoles.keySet());
        changed.removeIf(id -> oldRoles.getOrDefault(id, Set.of()).equals(newRoles.getOrDefault(id, Set.of())));
        return changed;
    }

    private Map<UUID, Set<UUID>> legacyRolesByApp(Set<AppRole> roles) {
        return roles.stream().filter(AppRole::isLegacySync)
                .collect(Collectors.groupingBy(role -> role.getApp().getId(),
                        Collectors.mapping(AppRole::getId, Collectors.toSet())));
    }

    private Set<AppRole> currentRoles(UserProfile profile) {
        return profile.getAppRoles() == null ? new HashSet<>() : new HashSet<>(profile.getAppRoles());
    }

    private UpdateAppRolesResult result(Set<AppRole> roles, String message) {
        return new UpdateAppRolesResult(true, message, mapper.toViewList(List.copyOf(roles)));
    }
}
