package uk.gov.justice.laa.datauserapi.application.command.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import jakarta.persistence.EntityManager;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.mockito.InOrder;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.access.AccessDeniedException;
import uk.gov.justice.laa.datauserapi.application.command.mapper.AppRoleMutationMapper;
import uk.gov.justice.laa.datauserapi.application.command.policy.RoleManagementPermissionPolicy;
import uk.gov.justice.laa.datauserapi.application.command.shared.repository.AppCommandRepository;
import uk.gov.justice.laa.datauserapi.application.command.shared.repository.AppRoleCommandRepository;
import uk.gov.justice.laa.datauserapi.application.command.shared.repository.EntraUserCommandRepository;
import uk.gov.justice.laa.datauserapi.application.command.shared.repository.RoleAssignmentCommandRepository;
import uk.gov.justice.laa.datauserapi.application.command.shared.repository.UserProfileCommandRepository;
import uk.gov.justice.laa.datauserapi.application.command.userprofile.AssignAppRolesCommand;
import uk.gov.justice.laa.datauserapi.application.command.userprofile.RemoveAppRolesCommand;
import uk.gov.justice.laa.datauserapi.application.command.userprofile.UpdateAppRolesCommand;
import uk.gov.justice.laa.datauserapi.client.ts.TechServicesClient;
import uk.gov.justice.laa.datauserapi.contracts.domain.UserType;
import uk.gov.justice.laa.datauserapi.dto.AuthenticatedAppRole;
import uk.gov.justice.laa.datauserapi.dto.AuthenticatedEntraUser;
import uk.gov.justice.laa.datauserapi.dto.AuthenticatedUserProfile;
import uk.gov.justice.laa.datauserapi.entity.App;
import uk.gov.justice.laa.datauserapi.entity.AppRole;
import uk.gov.justice.laa.datauserapi.entity.EntraUser;
import uk.gov.justice.laa.datauserapi.entity.UserProfile;
import uk.gov.justice.laa.datauserapi.exception.RoleManagementValidationException;
import uk.gov.justice.laa.datauserapi.exception.UserProfileNotFoundException;
import uk.gov.justice.laa.datauserapi.model.AppType;
import uk.gov.justice.laa.datauserapi.model.Permission;

@ExtendWith(MockitoExtension.class)
class AppRoleMutationServiceTest {
    @Mock
    private EntraUserCommandRepository entraUserRepository;
    @Mock
    private UserProfileCommandRepository profileRepository;
    @Mock
    private AppRoleCommandRepository roleRepository;
    @Mock
    private AppCommandRepository appRepository;
    @Mock
    private RoleAssignmentCommandRepository assignmentRepository;
    @Mock
    private TechServicesClient techServicesClient;
    @Mock
    private EntityManager entityManager;

    private AppRoleMutationService service;
    private UUID profileId;
    private UUID accountId;
    private UUID actorId;
    private UserProfile profile;
    private AuthenticatedEntraUser actor;

    @BeforeEach
    void setUp() {
        AppRoleMutationValidator validator = new AppRoleMutationValidator(
                roleRepository, appRepository, assignmentRepository);
        TechServicesRoleGroupUpdater groupUpdater =
                new TechServicesRoleGroupUpdater(roleRepository, techServicesClient);
        service = new AppRoleMutationService(entraUserRepository, profileRepository,
                validator, groupUpdater, new AppRoleMutationMapper(), new RoleManagementPermissionPolicy(), entityManager);
        profileId = UUID.randomUUID();
        accountId = UUID.randomUUID();
        actorId = UUID.randomUUID();
        EntraUser user = EntraUser.builder().id(accountId).entraOid("user-oid").build();
        profile = UserProfile.builder().id(profileId).entraUser(user).userType(UserType.INTERNAL)
                .appRoles(new HashSet<>()).build();
        when(profileRepository.findRoleManagementAccountId(profileId)).thenReturn(Optional.of(accountId));
        when(entraUserRepository.findByIdForUpdate(accountId)).thenReturn(Optional.of(user));
        when(profileRepository.findByIdForUpdate(profileId)).thenReturn(Optional.of(profile));

        AuthenticatedAppRole actorRole = new AuthenticatedAppRole(UUID.randomUUID(), "Admin", 0, "ADMIN",
                false, null, null, "Admin", true, null,
                Set.of(Permission.ASSIGN_INTERNAL_USER_ROLES, Permission.REMOVE_INTERNAL_USER_ROLES));
        AuthenticatedUserProfile activeProfile = AuthenticatedUserProfile.builder()
                .activeProfile(true).userType(UserType.INTERNAL).appRoles(Set.of(actorRole)).build();
        actor = AuthenticatedEntraUser.builder().id(actorId).entraOid("actor-oid")
                .activeProfile(activeProfile).build();
    }

    @Test
    void lockedNoOpUpdateRequiresProfileVisibility() {
        assertThatThrownBy(() -> service.update(new UpdateAppRolesCommand(profileId, Map.of()), actor))
                .isInstanceOf(AccessDeniedException.class);
        verifyNoInteractions(techServicesClient);
        verify(profileRepository, never()).saveAndFlush(any());
    }

    @Test
    void profileRemovedBeforeLockUsesGenericProfileNotFound() {
        when(profileRepository.findByIdForUpdate(profileId)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.remove(new RemoveAppRolesCommand(profileId, null, null), actor))
                .isInstanceOf(UserProfileNotFoundException.class);
        verifyNoInteractions(techServicesClient);
        verify(profileRepository, never()).saveAndFlush(any());
    }

    @Test
    void assignCallsTechServicesBeforePersistingAndQueuesEligibleCcmsWork() {
        UUID roleId = UUID.randomUUID();
        AppRole role = role(roleId, false, true);
        when(roleRepository.findEnabledRoles(Set.of(roleId))).thenReturn(List.of(role));
        when(assignmentRepository.findRoleIdsAllowedForAssignment(eq(Set.of(roleId)), any())).thenReturn(Set.of());
        when(assignmentRepository.findRoleIdsWithAssignmentRestrictions(Set.of(roleId))).thenReturn(Set.of());
        when(roleRepository.findRolesAcrossUserProfiles(accountId, profileId)).thenReturn(List.of());

        var outcome = service.assign(new AssignAppRolesCommand(profileId, Set.of(roleId)), actor);

        assertThat(outcome.ccmsRoleChange()).isNotNull();
        assertThat(outcome.ccmsRoleChange().changedAppIds()).containsExactly(role.getApp().getId());
        assertThat(outcome.result().success()).isTrue();
        assertThat(outcome.result().appRoles().items()).hasSize(1);
        assertThat(profile.getAppRoles()).containsExactly(role);
        assertThat(profile.isLastCcmsSyncSuccessful()).isFalse();
        InOrder order = inOrder(techServicesClient, profileRepository);
        order.verify(techServicesClient).updateUserSecurityGroups("user-oid", Set.of("application-group"));
        order.verify(profileRepository).saveAndFlush(profile);
    }

    @Test
    void noOpAssignmentSkipsTechServicesCcmsAndPersistenceAfterValidatingRequestedRole() {
        UUID roleId = UUID.randomUUID();
        AppRole role = role(roleId, false, true);
        profile.getAppRoles().add(role);
        when(roleRepository.findEnabledRoles(Set.of(roleId))).thenReturn(List.of(role));

        var outcome = service.assign(new AssignAppRolesCommand(profileId, Set.of(roleId)), actor);

        assertThat(outcome.ccmsRoleChange()).isNull();
        assertThat(outcome.result().success()).isTrue();
        assertThat(outcome.result().message()).isEqualTo("No role changes were required.");
        verifyNoInteractions(techServicesClient);
        verify(profileRepository, never()).saveAndFlush(any());
        verify(assignmentRepository).findRoleIdsAllowedForAssignment(eq(Set.of(roleId)), any());
        verify(assignmentRepository).findRoleIdsWithAssignmentRestrictions(Set.of(roleId));
        verifyNoInteractions(techServicesClient);
    }

    @Test
    void assigningAuthzRoleWithoutRoleAssignmentMappingIsDeniedBeforeTechServices() {
        UUID roleId = UUID.randomUUID();
        AppRole role = role(roleId, true, false);
        when(roleRepository.findEnabledRoles(Set.of(roleId))).thenReturn(List.of(role));
        when(assignmentRepository.findRoleIdsAllowedForAssignment(eq(Set.of(roleId)), any())).thenReturn(Set.of());
        when(assignmentRepository.findRoleIdsWithAssignmentRestrictions(Set.of(roleId))).thenReturn(Set.of());

        assertThatThrownBy(() -> service.assign(new AssignAppRolesCommand(profileId, Set.of(roleId)), actor))
                .isInstanceOf(RoleManagementValidationException.class);

        verifyNoInteractions(techServicesClient);
        verify(profileRepository, never()).saveAndFlush(any());
    }

    @Test
    void restrictedNonAuthzRoleIsAllowedWhenActorHasItsAssignmentMapping() {
        UUID roleId = UUID.randomUUID();
        AppRole role = role(roleId, false, false);
        role.setUserTypeRestriction(new UserType[]{UserType.INTERNAL});
        when(roleRepository.findEnabledRoles(Set.of(roleId))).thenReturn(List.of(role));
        when(assignmentRepository.findRoleIdsAllowedForAssignment(eq(Set.of(roleId)), any())).thenReturn(Set.of(roleId));
        when(assignmentRepository.findRoleIdsWithAssignmentRestrictions(Set.of(roleId))).thenReturn(Set.of(roleId));
        when(roleRepository.findRolesAcrossUserProfiles(accountId, profileId)).thenReturn(List.of());

        assertThat(service.assign(new AssignAppRolesCommand(profileId, Set.of(roleId)), actor).result().success())
                .isTrue();
        verify(techServicesClient).updateUserSecurityGroups("user-oid", Set.of("application-group"));
    }

    @Test
    void removeOnlyUpdateRetainsRestrictedRoleWithoutAssignmentPermissionOrMapping() {
        UUID retainedId = UUID.randomUUID();
        UUID removedId = UUID.randomUUID();
        AppRole retained = role(retainedId, true, false);
        AppRole removed = role(removedId, false, false);
        removed.setApp(retained.getApp());
        retained.setUserTypeRestriction(new UserType[]{UserType.INTERNAL});
        profile.getAppRoles().addAll(Set.of(retained, removed));
        AuthenticatedAppRole removePermission = new AuthenticatedAppRole(UUID.randomUUID(), "Admin", 0, "ADMIN",
                false, null, null, "Admin", true, null, Set.of(Permission.REMOVE_INTERNAL_USER_ROLES));
        AuthenticatedEntraUser removeOnlyActor = AuthenticatedEntraUser.builder().id(actorId).entraOid("actor-oid")
                .activeProfile(AuthenticatedUserProfile.builder().activeProfile(true).userType(UserType.INTERNAL)
                        .appRoles(Set.of(removePermission)).build()).build();
        UUID appId = retained.getApp().getId();
        when(appRepository.findEnabledApps(Set.of(appId))).thenReturn(List.of(retained.getApp()));
        when(roleRepository.findEnabledRoles(Set.of(retainedId))).thenReturn(List.of(retained));
        when(roleRepository.findRolesAcrossUserProfiles(accountId, profileId)).thenReturn(List.of());

        var outcome = service.update(new UpdateAppRolesCommand(profileId, Map.of(appId, Set.of(retainedId))),
                removeOnlyActor);

        assertThat(outcome.result().success()).isTrue();
        assertThat(profile.getAppRoles()).containsExactly(retained);
        verifyNoInteractions(assignmentRepository);
        verify(techServicesClient).updateUserSecurityGroups("user-oid", Set.of());
        verify(profileRepository).saveAndFlush(profile);
    }

    @Test
    void updateStillRejectsNewRestrictedRoleWithoutAssignmentMapping() {
        UUID retainedId = UUID.randomUUID();
        UUID addedId = UUID.randomUUID();
        AppRole retained = role(retainedId, false, false);
        AppRole added = role(addedId, true, false);
        added.setApp(retained.getApp());
        profile.getAppRoles().add(retained);
        UUID appId = retained.getApp().getId();
        when(appRepository.findEnabledApps(Set.of(appId))).thenReturn(List.of(retained.getApp()));
        when(roleRepository.findEnabledRoles(Set.of(retainedId, addedId))).thenReturn(List.of(retained, added));

        assertThatThrownBy(() -> service.update(
                new UpdateAppRolesCommand(profileId, Map.of(appId, Set.of(retainedId, addedId))), actor))
                .isInstanceOf(RoleManagementValidationException.class);

        verify(assignmentRepository).findRoleIdsAllowedForAssignment(eq(Set.of(addedId)), any());
        verify(assignmentRepository).findRoleIdsWithAssignmentRestrictions(Set.of(addedId));
        verifyNoInteractions(techServicesClient);
        verify(profileRepository, never()).saveAndFlush(any());
    }

    @Test
    void updateStillValidatesTargetRestrictionsForRetainedRoles() {
        UUID retainedId = UUID.randomUUID();
        UUID removedId = UUID.randomUUID();
        AppRole retained = role(retainedId, false, false);
        retained.setUserTypeRestriction(new UserType[]{UserType.EXTERNAL});
        AppRole removed = role(removedId, false, false);
        removed.setApp(retained.getApp());
        profile.getAppRoles().addAll(Set.of(retained, removed));
        UUID appId = retained.getApp().getId();
        when(appRepository.findEnabledApps(Set.of(appId))).thenReturn(List.of(retained.getApp()));
        when(roleRepository.findEnabledRoles(Set.of(retainedId))).thenReturn(List.of(retained));

        assertThatThrownBy(() -> service.update(
                new UpdateAppRolesCommand(profileId, Map.of(appId, Set.of(retainedId))), actor))
                .isInstanceOf(RoleManagementValidationException.class);

        verifyNoInteractions(assignmentRepository, techServicesClient);
        verify(profileRepository, never()).saveAndFlush(any());
    }

    @Test
    void targetUserTypeRestrictionIsValidatedBeforeExternalOrLocalChanges() {
        UUID roleId = UUID.randomUUID();
        AppRole role = role(roleId, false, false);
        role.setUserTypeRestriction(new UserType[]{UserType.EXTERNAL});
        when(roleRepository.findEnabledRoles(Set.of(roleId))).thenReturn(List.of(role));

        assertThatThrownBy(() -> service.assign(new AssignAppRolesCommand(profileId, Set.of(roleId)), actor))
                .isInstanceOf(RoleManagementValidationException.class);

        verifyNoInteractions(techServicesClient);
        verify(profileRepository, never()).saveAndFlush(any());
    }

    @ParameterizedTest
    @CsvSource({"INTERNAL, true", "INTERNAL, false", "EXTERNAL, true", "EXTERNAL, false"})
    void emptyUserTypeRestrictionAllowsAssignmentAndUpdateForBothUserTypes(UserType targetType, boolean assign) {
        UUID roleId = UUID.randomUUID();
        AppRole role = role(roleId, false, false);
        role.setUserTypeRestriction(new UserType[0]);
        profile.setUserType(targetType);
        Permission permission = targetType == UserType.INTERNAL
                ? Permission.ASSIGN_INTERNAL_USER_ROLES : Permission.ASSIGN_EXTERNAL_USER_ROLES;
        AuthenticatedAppRole actorRole = new AuthenticatedAppRole(UUID.randomUUID(), "Admin", 0, "ADMIN",
                false, null, null, "Admin", true, null, Set.of(permission));
        AuthenticatedEntraUser permittedActor = AuthenticatedEntraUser.builder().id(actorId).entraOid("actor-oid")
                .activeProfile(AuthenticatedUserProfile.builder().activeProfile(true).userType(UserType.INTERNAL)
                        .appRoles(Set.of(actorRole)).build()).build();
        when(roleRepository.findEnabledRoles(Set.of(roleId))).thenReturn(List.of(role));
        if (!assign) {
            when(appRepository.findEnabledApps(Set.of(role.getApp().getId()))).thenReturn(List.of(role.getApp()));
        }

        var outcome = assign
                ? service.assign(new AssignAppRolesCommand(profileId, Set.of(roleId)), permittedActor)
                : service.update(new UpdateAppRolesCommand(profileId, Map.of(role.getApp().getId(), Set.of(roleId))),
                        permittedActor);

        assertThat(outcome.result().success()).isTrue();
        assertThat(profile.getAppRoles()).containsExactly(role);
        verify(techServicesClient).updateUserSecurityGroups("user-oid", Set.of("application-group"));
        verify(profileRepository).saveAndFlush(profile);
    }

    @Test
    void removingTheFinalLegacyRoleRequestsAnEmptyApplicationNotification() {
        UUID roleId = UUID.randomUUID();
        AppRole role = role(roleId, false, true);
        profile.getAppRoles().add(role);
        profile.setLastCcmsSyncSuccessful(true);
        when(roleRepository.findAllById(Set.of(roleId))).thenReturn(List.of(role));
        when(roleRepository.findRolesAcrossUserProfiles(accountId, profileId)).thenReturn(List.of());

        var outcome = service.remove(new RemoveAppRolesCommand(profileId, null, Set.of(roleId)), actor);

        assertThat(outcome.ccmsRoleChange()).isNotNull();
        assertThat(outcome.ccmsRoleChange().changedAppIds()).containsExactly(role.getApp().getId());
        assertThat(outcome.ccmsRoleChange().previouslySynchronised()).isTrue();
        assertThat(profile.isLastCcmsSyncSuccessful()).isFalse();
        verify(techServicesClient).updateUserSecurityGroups("user-oid", Set.of());
        verify(profileRepository).saveAndFlush(profile);
    }

    @Test
    void removingWithNoSelectorsIsAnIdempotentNoOp() {
        var outcome = service.remove(new RemoveAppRolesCommand(profileId, null, null), actor);

        assertThat(outcome.result().success()).isTrue();
        assertThat(outcome.result().message()).isEqualTo("No role changes were required.");
        verifyNoInteractions(techServicesClient);
        verify(profileRepository, never()).saveAndFlush(any());
    }

    @Test
    void removingUnknownRoleDoesNotMutateProfile() {
        UUID roleId = UUID.randomUUID();
        when(roleRepository.findAllById(Set.of(roleId))).thenReturn(List.of());

        assertThatThrownBy(() -> service.remove(new RemoveAppRolesCommand(profileId, null, Set.of(roleId)), actor))
                .isInstanceOf(RoleManagementValidationException.class);

        verifyNoInteractions(techServicesClient);
        verify(profileRepository, never()).saveAndFlush(any());
    }

    @Test
    void removingRoleNotAssignedToTargetDoesNotMutateProfile() {
        UUID roleId = UUID.randomUUID();
        when(roleRepository.findAllById(Set.of(roleId))).thenReturn(List.of(role(roleId, false, false)));

        assertThatThrownBy(() -> service.remove(new RemoveAppRolesCommand(profileId, null, Set.of(roleId)), actor))
                .isInstanceOf(RoleManagementValidationException.class);

        verifyNoInteractions(techServicesClient);
        verify(profileRepository, never()).saveAndFlush(any());
    }

    @Test
    void actualRoleChangeCallsTechServicesEvenWhenGroupUnionIsUnchanged() {
        UUID oldRoleId = UUID.randomUUID();
        UUID newRoleId = UUID.randomUUID();
        App app = App.builder().id(UUID.randomUUID()).name("Application").ordinal(1)
                .appType(AppType.LAA).securityGroupOid("application-group").build();
        AppRole oldRole = AppRole.builder().id(oldRoleId).app(app).name("Old").ordinal(1)
                .roleIdentifier("OLD").authzRole(false).legacySync(false).build();
        AppRole newRole = AppRole.builder().id(newRoleId).app(app).name("New").ordinal(2)
                .roleIdentifier("NEW").authzRole(false).legacySync(false).build();
        profile.getAppRoles().add(oldRole);
        when(roleRepository.findEnabledRoles(Set.of(newRoleId))).thenReturn(List.of(newRole));
        when(assignmentRepository.findRoleIdsAllowedForAssignment(eq(Set.of(newRoleId)), any())).thenReturn(Set.of());
        when(assignmentRepository.findRoleIdsWithAssignmentRestrictions(Set.of(newRoleId))).thenReturn(Set.of());
        when(roleRepository.findRolesAcrossUserProfiles(accountId, profileId)).thenReturn(List.of());

        service.assign(new AssignAppRolesCommand(profileId, Set.of(newRoleId)), actor);

        verify(techServicesClient).updateUserSecurityGroups("user-oid", Set.of("application-group"));
        verify(profileRepository).saveAndFlush(profile);
    }

    @Test
    void idempotentAssignmentStillRejectsTargetRestrictionViolation() {
        UUID roleId = UUID.randomUUID();
        AppRole role = role(roleId, false, false);
        role.setUserTypeRestriction(new UserType[]{UserType.EXTERNAL});
        profile.getAppRoles().add(role);
        when(roleRepository.findEnabledRoles(Set.of(roleId))).thenReturn(List.of(role));

        assertThatThrownBy(() -> service.assign(new AssignAppRolesCommand(profileId, Set.of(roleId)), actor))
                .isInstanceOf(RoleManagementValidationException.class);

        verifyNoInteractions(techServicesClient);
        verify(profileRepository, never()).saveAndFlush(any());
    }

    @Test
    void idempotentAssignmentStillRejectsMissingRoleAssignmentMapping() {
        UUID roleId = UUID.randomUUID();
        AppRole role = role(roleId, true, false);
        profile.getAppRoles().add(role);
        when(roleRepository.findEnabledRoles(Set.of(roleId))).thenReturn(List.of(role));
        when(assignmentRepository.findRoleIdsAllowedForAssignment(eq(Set.of(roleId)), any())).thenReturn(Set.of());
        when(assignmentRepository.findRoleIdsWithAssignmentRestrictions(Set.of(roleId))).thenReturn(Set.of());

        assertThatThrownBy(() -> service.assign(new AssignAppRolesCommand(profileId, Set.of(roleId)), actor))
                .isInstanceOf(RoleManagementValidationException.class);

        verifyNoInteractions(techServicesClient);
        verify(profileRepository, never()).saveAndFlush(any());
    }

    @Test
    void lockedMutationRechecksPermissionForTheActualRoleDelta() {
        UUID roleId = UUID.randomUUID();
        AppRole role = role(roleId, false, false);
        profile.getAppRoles().add(role);
        AuthenticatedAppRole assignRole = new AuthenticatedAppRole(UUID.randomUUID(), "Admin", 0, "ADMIN",
                false, null, null, "Admin", true, null, Set.of(Permission.ASSIGN_INTERNAL_USER_ROLES));
        actor = AuthenticatedEntraUser.builder().id(actorId).entraOid("actor-oid")
                .activeProfile(AuthenticatedUserProfile.builder().userType(UserType.INTERNAL)
                        .activeProfile(true).appRoles(Set.of(assignRole)).build()).build();
        when(roleRepository.findAllById(Set.of(roleId))).thenReturn(List.of(role));

        assertThatThrownBy(() -> service.remove(
                new RemoveAppRolesCommand(profileId, null, Set.of(roleId)), actor))
                .isInstanceOf(AccessDeniedException.class);

        verifyNoInteractions(techServicesClient);
        verify(profileRepository, never()).saveAndFlush(any());
    }

    @ParameterizedTest
    @CsvSource({
        "INTERNAL, true, ASSIGN_EXTERNAL_USER_ROLES",
        "EXTERNAL, true, ASSIGN_INTERNAL_USER_ROLES",
        "INTERNAL, false, REMOVE_EXTERNAL_USER_ROLES",
        "EXTERNAL, false, REMOVE_INTERNAL_USER_ROLES"
    })
    void lockedNoOpRechecksOperationPermissionForTargetType(
            UserType targetType, boolean assign, Permission wrongPermission) {
        profile.setUserType(targetType);
        AuthenticatedAppRole wrongRole = new AuthenticatedAppRole(UUID.randomUUID(), "Admin", 0, "ADMIN",
                false, null, null, "Admin", true, null, Set.of(wrongPermission));
        AuthenticatedEntraUser wrongActor = AuthenticatedEntraUser.builder().id(actorId).entraOid("actor-oid")
                .activeProfile(AuthenticatedUserProfile.builder().userType(UserType.INTERNAL)
                        .activeProfile(true).appRoles(Set.of(wrongRole)).build()).build();
        UUID roleId = UUID.randomUUID();
        if (assign) {
            AppRole role = role(roleId, false, false);
            profile.getAppRoles().add(role);
            when(roleRepository.findEnabledRoles(Set.of(roleId))).thenReturn(List.of(role));
        }

        assertThatThrownBy(() -> {
            if (assign) {
                service.assign(new AssignAppRolesCommand(profileId, Set.of(roleId)), wrongActor);
            } else {
                service.remove(new RemoveAppRolesCommand(profileId, null, null), wrongActor);
            }
        }).isInstanceOf(AccessDeniedException.class);

        verify(profileRepository).findByIdForUpdate(profileId);
        verifyNoInteractions(techServicesClient);
        verify(profileRepository, never()).saveAndFlush(any());
    }

    @Test
    void lockedMutationAcceptsPermissionsFromNonAuthzRole() {
        UUID roleId = UUID.randomUUID();
        AppRole role = role(roleId, false, false);
        profile.getAppRoles().add(role);
        AuthenticatedAppRole removeRole = new AuthenticatedAppRole(UUID.randomUUID(), "App role", 0, "APP",
                false, null, null, "App role", false, null, Set.of(Permission.REMOVE_INTERNAL_USER_ROLES));
        actor = AuthenticatedEntraUser.builder().id(actorId).entraOid("actor-oid")
                .activeProfile(AuthenticatedUserProfile.builder().activeProfile(true).userType(UserType.INTERNAL)
                        .appRoles(Set.of(removeRole)).build()).build();
        when(roleRepository.findAllById(Set.of(roleId))).thenReturn(List.of(role));
        when(roleRepository.findRolesAcrossUserProfiles(accountId, profileId)).thenReturn(List.of());

        assertThat(service.remove(new RemoveAppRolesCommand(profileId, null, Set.of(roleId)), actor).result().success())
                .isTrue();
        verify(profileRepository).saveAndFlush(profile);
    }

    private AppRole role(UUID id, boolean authz, boolean legacySync) {
        App app = App.builder().id(UUID.randomUUID()).name("Application").ordinal(1)
                .appType(authz ? AppType.AUTHZ : AppType.LAA)
                .securityGroupOid("application-group").build();
        return AppRole.builder().id(id).app(app).name("Role").ordinal(1).roleIdentifier("ROLE")
                .description("Role description").authzRole(authz).legacySync(legacySync).build();
    }
}
