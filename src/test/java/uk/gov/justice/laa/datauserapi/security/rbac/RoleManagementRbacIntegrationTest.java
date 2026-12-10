package uk.gov.justice.laa.datauserapi.security.rbac;

import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.mockito.Mockito.clearInvocations;
import static org.mockito.Mockito.verify;

import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.aop.support.AopUtils;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.authentication.TestingAuthenticationToken;
import org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.test.context.junit.jupiter.SpringJUnitConfig;
import uk.gov.justice.laa.datauserapi.application.command.handler.AssignAppRolesHandler;
import uk.gov.justice.laa.datauserapi.application.command.handler.RemoveAppRolesHandler;
import uk.gov.justice.laa.datauserapi.application.command.handler.UpdateAppRolesHandler;
import uk.gov.justice.laa.datauserapi.application.command.policy.RoleManagementPermissionPolicy;
import uk.gov.justice.laa.datauserapi.application.command.policy.ProviderAdminProfileFirmScopePolicy;
import uk.gov.justice.laa.datauserapi.application.command.service.AppRoleMutationService;
import uk.gov.justice.laa.datauserapi.application.command.service.RoleManagementPolicyInputResolver;
import uk.gov.justice.laa.datauserapi.application.command.service.RoleMutationCompletionService;
import uk.gov.justice.laa.datauserapi.application.command.service.UserCommandService;
import uk.gov.justice.laa.datauserapi.application.command.shared.repository.UserProfileCommandRepository;
import uk.gov.justice.laa.datauserapi.application.command.userprofile.AssignAppRolesCommand;
import uk.gov.justice.laa.datauserapi.dto.AuthenticatedEntraUser;
import uk.gov.justice.laa.datauserapi.dto.AuthenticatedAppRole;
import uk.gov.justice.laa.datauserapi.dto.AuthenticatedUserProfile;
import uk.gov.justice.laa.datauserapi.contracts.domain.UserType;
import uk.gov.justice.laa.datauserapi.entity.App;
import uk.gov.justice.laa.datauserapi.entity.AppRole;
import uk.gov.justice.laa.datauserapi.entity.UserProfile;
import uk.gov.justice.laa.datauserapi.entity.Firm;
import uk.gov.justice.laa.datauserapi.exception.UserProfileNotFoundException;
import uk.gov.justice.laa.datauserapi.application.command.userprofile.UpdateAppRolesCommand;
import uk.gov.justice.laa.datauserapi.application.command.userprofile.RemoveAppRolesCommand;
import uk.gov.justice.laa.datauserapi.model.AppType;
import uk.gov.justice.laa.datauserapi.model.Permission;

@SpringJUnitConfig(RoleManagementRbacIntegrationTest.Config.class)
class RoleManagementRbacIntegrationTest {
    @jakarta.annotation.Resource
    private AssignAppRolesHandler handler;
    @jakarta.annotation.Resource
    private RemoveAppRolesHandler removeHandler;
    @jakarta.annotation.Resource
    private UpdateAppRolesHandler updateHandler;
    @jakarta.annotation.Resource
    private AppRoleMutationService mutationService;
    @jakarta.annotation.Resource
    private UserProfileCommandRepository profileRepository;

    @BeforeEach
    void clearMockInvocations() {
        clearInvocations(mutationService);
        assertThat(AopUtils.isAopProxy(handler)).isTrue();
        assertThat(AopUtils.isAopProxy(removeHandler)).isTrue();
        assertThat(AopUtils.isAopProxy(updateHandler)).isTrue();
    }

    @AfterEach
    void clearAuthentication() {
        SecurityContextHolder.clearContext();
    }

    @Test
    void internalRolePermissionCannotAssignRolesToExternalProfileThroughProxiedHandler() {
        UUID profileId = UUID.randomUUID();
        UUID roleId = UUID.randomUUID();
        UserProfile target = UserProfile.builder().id(profileId).userType(UserType.EXTERNAL).appRoles(Set.of()).build();
        AuthenticatedEntraUser actor = RbacTestActors.actorWith(Permission.ASSIGN_INTERNAL_USER_ROLES);
        SecurityContextHolder.getContext().setAuthentication(
                new TestingAuthenticationToken("actor", null, "SCOPE_user_data.admin"));
        when(profileRepository.findRoleManagementProfile(profileId)).thenReturn(java.util.Optional.of(target));

        assertThatThrownBy(() -> handler.handle(new AssignAppRolesCommand(profileId, Set.of(roleId)), actor))
                .isInstanceOf(AccessDeniedException.class);

        verifyNoInteractions(mutationService);
    }

    @Test
    void updateRequiringBothAddsAndRemovalsCannotPassWithOnlyAssignPermission() {
        UUID profileId = UUID.randomUUID();
        UUID appId = UUID.randomUUID();
        UUID oldRoleId = UUID.randomUUID();
        UUID newRoleId = UUID.randomUUID();
        App app = App.builder().id(appId).name("Application").ordinal(1).appType(AppType.LAA).build();
        AppRole existing = AppRole.builder().id(oldRoleId).app(app).name("Old role").ordinal(1).build();
        UserProfile target = UserProfile.builder().id(profileId).userType(UserType.INTERNAL)
                .appRoles(Set.of(existing)).build();
        AuthenticatedEntraUser actor = RbacTestActors.actorWith(Permission.ASSIGN_INTERNAL_USER_ROLES);
        SecurityContextHolder.getContext().setAuthentication(
                new TestingAuthenticationToken("actor", null, "SCOPE_user_data.admin"));
        when(profileRepository.findRoleManagementProfile(profileId)).thenReturn(java.util.Optional.of(target));

        assertThatThrownBy(() -> updateHandler.handle(
                new UpdateAppRolesCommand(profileId, java.util.Map.of(appId, Set.of(newRoleId))), actor))
                .isInstanceOf(AccessDeniedException.class);

        verifyNoInteractions(mutationService);
    }

    @ParameterizedTest(name = "{0} no-op {1} with {2}: allowed={3}")
    @CsvSource({
        "INTERNAL, ASSIGN, ASSIGN_INTERNAL_USER_ROLES, true",
        "INTERNAL, ASSIGN, ASSIGN_EXTERNAL_USER_ROLES, false",
        "INTERNAL, ASSIGN, REMOVE_INTERNAL_USER_ROLES, false",
        "EXTERNAL, ASSIGN, ASSIGN_EXTERNAL_USER_ROLES, true",
        "EXTERNAL, ASSIGN, ASSIGN_INTERNAL_USER_ROLES, false",
        "EXTERNAL, ASSIGN, REMOVE_EXTERNAL_USER_ROLES, false",
        "INTERNAL, REMOVE, REMOVE_INTERNAL_USER_ROLES, true",
        "INTERNAL, REMOVE, REMOVE_EXTERNAL_USER_ROLES, false",
        "INTERNAL, REMOVE, ASSIGN_INTERNAL_USER_ROLES, false",
        "EXTERNAL, REMOVE, REMOVE_EXTERNAL_USER_ROLES, true",
        "EXTERNAL, REMOVE, REMOVE_INTERNAL_USER_ROLES, false",
        "EXTERNAL, REMOVE, ASSIGN_EXTERNAL_USER_ROLES, false"
    })
    void noOpAssignAndRemoveRequireTargetTypePermission(
            UserType targetType, RoleOperation operation, Permission permission, boolean allowed) {
        UUID profileId = UUID.randomUUID();
        UUID roleId = UUID.randomUUID();
        UserProfile target = UserProfile.builder().id(profileId).userType(targetType)
                .appRoles(Set.of(role(roleId, app()))).build();
        AuthenticatedEntraUser actor = RbacTestActors.actorWith(permission);
        AssignAppRolesCommand assign = new AssignAppRolesCommand(profileId, Set.of(roleId));
        RemoveAppRolesCommand remove = new RemoveAppRolesCommand(profileId, null, null);
        authenticate();
        when(profileRepository.findRoleManagementProfile(profileId)).thenReturn(Optional.of(target));

        Runnable invoke = operation == RoleOperation.ASSIGN
                ? () -> handler.handle(assign, actor) : () -> removeHandler.handle(remove, actor);
        if (allowed) {
            invoke.run();
            if (operation == RoleOperation.ASSIGN) {
                verify(mutationService).assign(assign, actor);
            } else {
                verify(mutationService).remove(remove, actor);
            }
        } else {
            assertThatThrownBy(invoke::run).isInstanceOf(AccessDeniedException.class);
            verifyNoInteractions(mutationService);
        }
    }

    @Test
    void updateAdditionRequiresOnlyAssignPermission() {
        UUID profileId = UUID.randomUUID();
        UUID appId = UUID.randomUUID();
        UUID roleId = UUID.randomUUID();
        UserProfile target = UserProfile.builder().id(profileId).userType(UserType.INTERNAL)
                .appRoles(Set.of()).build();
        AuthenticatedEntraUser actor = RbacTestActors.actorWith(Permission.ASSIGN_INTERNAL_USER_ROLES);
        SecurityContextHolder.getContext().setAuthentication(
                new TestingAuthenticationToken("actor", null, "SCOPE_user_data.admin"));
        when(profileRepository.findRoleManagementProfile(profileId)).thenReturn(java.util.Optional.of(target));

        updateHandler.handle(new UpdateAppRolesCommand(profileId, java.util.Map.of(appId, Set.of(roleId))), actor);

        org.mockito.Mockito.verify(mutationService).update(
                new UpdateAppRolesCommand(profileId, java.util.Map.of(appId, Set.of(roleId))), actor);
    }

    @Test
    void noOpUpdateRequiresNeitherAssignNorRemovePermission() {
        UUID profileId = UUID.randomUUID();
        UUID appId = UUID.randomUUID();
        UUID roleId = UUID.randomUUID();
        App app = App.builder().id(appId).name("Application").ordinal(1).appType(AppType.LAA).build();
        AppRole existing = AppRole.builder().id(roleId).app(app).name("Role").ordinal(1).build();
        UserProfile target = UserProfile.builder().id(profileId).userType(UserType.INTERNAL)
                .appRoles(Set.of(existing)).build();
        AuthenticatedEntraUser actor = RbacTestActors.actorWith(Permission.VIEW_INTERNAL_USER);
        SecurityContextHolder.getContext().setAuthentication(
                new TestingAuthenticationToken("actor", null, "SCOPE_user_data.admin"));
        when(profileRepository.findRoleManagementProfile(profileId)).thenReturn(java.util.Optional.of(target));

        updateHandler.handle(new UpdateAppRolesCommand(profileId, java.util.Map.of(appId, Set.of(roleId))), actor);

        org.mockito.Mockito.verify(mutationService).update(
                new UpdateAppRolesCommand(profileId, java.util.Map.of(appId, Set.of(roleId))), actor);
    }

    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void noOpUpdateDeniesInternalActorWithoutProfileViewPermission(boolean emptySelection) {
        UUID profileId = UUID.randomUUID();
        UUID roleId = UUID.randomUUID();
        App app = app();
        UserProfile target = UserProfile.builder().id(profileId).userType(UserType.INTERNAL)
                .appRoles(Set.of(role(roleId, app))).build();
        AuthenticatedEntraUser actor = RbacTestActors.actorWith(Permission.ASSIGN_INTERNAL_USER_ROLES);
        authenticate();
        when(profileRepository.findRoleManagementProfile(profileId)).thenReturn(Optional.of(target));

        Map<UUID, Set<UUID>> selection = emptySelection ? Map.of() : Map.of(app.getId(), Set.of(roleId));
        assertThatThrownBy(() -> updateHandler.handle(new UpdateAppRolesCommand(profileId, selection), actor))
                .isInstanceOf(AccessDeniedException.class);
        verifyNoInteractions(mutationService);
    }

    @Test
    void noOpUpdateAppliesExternalOwnProfileAndSameFirmVisibility() {
        UUID firmId = UUID.randomUUID();
        AuthenticatedEntraUser actor = RbacTestActors.externalActorWith(firmId);
        UUID ownId = actor.activeProfile().id();
        UUID colleagueId = UUID.randomUUID();
        UserProfile own = UserProfile.builder().id(ownId).userType(UserType.EXTERNAL)
                .firm(Firm.builder().id(firmId).build()).appRoles(Set.of()).build();
        UserProfile colleague = UserProfile.builder().id(colleagueId).userType(UserType.EXTERNAL)
                .firm(Firm.builder().id(firmId).build()).appRoles(Set.of()).build();
        authenticate();
        when(profileRepository.findRoleManagementProfile(ownId)).thenReturn(Optional.of(own));
        when(profileRepository.findRoleManagementProfile(colleagueId)).thenReturn(Optional.of(colleague));

        UpdateAppRolesCommand ownCommand = new UpdateAppRolesCommand(ownId, Map.of());
        updateHandler.handle(ownCommand, actor);
        verify(mutationService).update(ownCommand, actor);
        clearInvocations(mutationService);
        assertThatThrownBy(() -> updateHandler.handle(new UpdateAppRolesCommand(colleagueId, Map.of()), actor))
                .isInstanceOf(AccessDeniedException.class);
        verifyNoInteractions(mutationService);

        AuthenticatedEntraUser viewer = RbacTestActors.externalActorWith(firmId, Permission.VIEW_EXTERNAL_USER);
        UpdateAppRolesCommand colleagueCommand = new UpdateAppRolesCommand(colleagueId, Map.of());
        updateHandler.handle(colleagueCommand, viewer);
        verify(mutationService).update(colleagueCommand, viewer);
    }

    @Test
    void missingProfileRaisesGenericProfileNotFoundForAllHandlersAndActorTypes() {
        UUID profileId = UUID.randomUUID();
        when(profileRepository.findRoleManagementProfile(profileId)).thenReturn(java.util.Optional.empty());
        SecurityContextHolder.getContext().setAuthentication(
                new TestingAuthenticationToken("actor", null, "SCOPE_user_data.admin"));

        for (AuthenticatedEntraUser actor : java.util.List.of(
                RbacTestActors.actorWith(Permission.ASSIGN_INTERNAL_USER_ROLES),
                RbacTestActors.externalActorWith(UUID.randomUUID(), Permission.ASSIGN_EXTERNAL_USER_ROLES))) {
            assertThatThrownBy(() -> handler.handle(new AssignAppRolesCommand(profileId, Set.of()), actor))
                    .isInstanceOf(UserProfileNotFoundException.class);
            assertThatThrownBy(() -> removeHandler.handle(new RemoveAppRolesCommand(profileId, null, null), actor))
                    .isInstanceOf(UserProfileNotFoundException.class);
            assertThatThrownBy(() -> updateHandler.handle(new UpdateAppRolesCommand(profileId, java.util.Map.of()), actor))
                    .isInstanceOf(UserProfileNotFoundException.class);
        }
        verifyNoInteractions(mutationService);
    }

    @Test
    void externalActorCannotManageProfileInAnotherFirmEvenForNoOp() {
        UUID profileId = UUID.randomUUID();
        UserProfile target = UserProfile.builder().id(profileId).userType(UserType.EXTERNAL)
                .firm(Firm.builder().id(UUID.randomUUID()).build()).appRoles(Set.of()).build();
        AuthenticatedEntraUser actor = RbacTestActors.externalActorWith(
                UUID.randomUUID(), Permission.REMOVE_EXTERNAL_USER_ROLES);
        when(profileRepository.findRoleManagementProfile(profileId)).thenReturn(java.util.Optional.of(target));
        SecurityContextHolder.getContext().setAuthentication(
                new TestingAuthenticationToken("actor", null, "SCOPE_user_data.admin"));

        assertThatThrownBy(() -> removeHandler.handle(new RemoveAppRolesCommand(profileId, null, null), actor))
                .isInstanceOf(AccessDeniedException.class);
        verifyNoInteractions(mutationService);
    }

    @Test
    void permissionsFromNonAuthzRolesCombineAcrossTheActiveProfile() {
        UUID profileId = UUID.randomUUID();
        UUID appId = UUID.randomUUID();
        UUID oldRoleId = UUID.randomUUID();
        UUID newRoleId = UUID.randomUUID();
        App app = App.builder().id(appId).name("Application").ordinal(1).appType(AppType.LAA).build();
        AppRole existing = AppRole.builder().id(oldRoleId).app(app).name("Old role").ordinal(1).build();
        UserProfile target = UserProfile.builder().id(profileId).userType(UserType.INTERNAL)
                .appRoles(Set.of(existing)).build();
        AuthenticatedAppRole assign = actorRole(false, Permission.ASSIGN_INTERNAL_USER_ROLES);
        AuthenticatedAppRole remove = actorRole(true, Permission.REMOVE_INTERNAL_USER_ROLES);
        AuthenticatedEntraUser actor = AuthenticatedEntraUser.builder()
                .activeProfile(AuthenticatedUserProfile.builder().activeProfile(true).userType(UserType.INTERNAL)
                        .appRoles(Set.of(assign, remove)).build()).build();
        UpdateAppRolesCommand command = new UpdateAppRolesCommand(profileId, java.util.Map.of(appId, Set.of(newRoleId)));
        when(profileRepository.findRoleManagementProfile(profileId)).thenReturn(java.util.Optional.of(target));
        SecurityContextHolder.getContext().setAuthentication(
                new TestingAuthenticationToken("actor", null, "SCOPE_user_data.admin"));

        updateHandler.handle(command, actor);

        org.mockito.Mockito.verify(mutationService).update(command, actor);
    }

    @Test
    void inactiveProfileIsDeniedEvenWhenItContainsThePermission() {
        UUID profileId = UUID.randomUUID();
        UserProfile target = UserProfile.builder().id(profileId).userType(UserType.INTERNAL).appRoles(Set.of()).build();
        AuthenticatedEntraUser actor = AuthenticatedEntraUser.builder()
                .activeProfile(AuthenticatedUserProfile.builder().activeProfile(false).userType(UserType.INTERNAL)
                        .appRoles(Set.of(actorRole(false, Permission.ASSIGN_INTERNAL_USER_ROLES))).build()).build();
        when(profileRepository.findRoleManagementProfile(profileId)).thenReturn(java.util.Optional.of(target));
        SecurityContextHolder.getContext().setAuthentication(
                new TestingAuthenticationToken("actor", null, "SCOPE_user_data.admin"));

        assertThatThrownBy(() -> handler.handle(new AssignAppRolesCommand(profileId, Set.of(UUID.randomUUID())), actor))
                .isInstanceOf(AccessDeniedException.class);
        verifyNoInteractions(mutationService);
    }

    @Test
    void externalActorWithNonAuthzPermissionCanManageSameFirm() {
        UUID profileId = UUID.randomUUID();
        UUID firmId = UUID.randomUUID();
        UUID roleId = UUID.randomUUID();
        UserProfile target = UserProfile.builder().id(profileId).userType(UserType.EXTERNAL)
                .firm(Firm.builder().id(firmId).build()).appRoles(Set.of()).build();
        AuthenticatedEntraUser actor = AuthenticatedEntraUser.builder()
                .activeProfile(AuthenticatedUserProfile.builder().activeProfile(true).userType(UserType.EXTERNAL)
                        .firmId(firmId).appRoles(Set.of(actorRole(false, Permission.ASSIGN_EXTERNAL_USER_ROLES)))
                        .build()).build();
        when(profileRepository.findRoleManagementProfile(profileId)).thenReturn(java.util.Optional.of(target));
        SecurityContextHolder.getContext().setAuthentication(
                new TestingAuthenticationToken("actor", null, "SCOPE_user_data.admin"));

        handler.handle(new AssignAppRolesCommand(profileId, Set.of(roleId)), actor);

        org.mockito.Mockito.verify(mutationService).assign(new AssignAppRolesCommand(profileId, Set.of(roleId)), actor);
    }

    @ParameterizedTest(name = "{0} {1} with {2}: allowed={3}")
    @CsvSource({
        "INTERNAL, ASSIGN, ASSIGN_INTERNAL_USER_ROLES, true",
        "INTERNAL, ASSIGN, ASSIGN_EXTERNAL_USER_ROLES, false",
        "INTERNAL, ASSIGN, REMOVE_INTERNAL_USER_ROLES, false",
        "EXTERNAL, ASSIGN, ASSIGN_EXTERNAL_USER_ROLES, true",
        "EXTERNAL, ASSIGN, ASSIGN_INTERNAL_USER_ROLES, false",
        "EXTERNAL, ASSIGN, REMOVE_EXTERNAL_USER_ROLES, false",
        "INTERNAL, REMOVE, REMOVE_INTERNAL_USER_ROLES, true",
        "INTERNAL, REMOVE, REMOVE_EXTERNAL_USER_ROLES, false",
        "INTERNAL, REMOVE, ASSIGN_INTERNAL_USER_ROLES, false",
        "EXTERNAL, REMOVE, REMOVE_EXTERNAL_USER_ROLES, true",
        "EXTERNAL, REMOVE, REMOVE_INTERNAL_USER_ROLES, false",
        "EXTERNAL, REMOVE, ASSIGN_EXTERNAL_USER_ROLES, false"
    })
    void assignAndRemoveRequirePermissionForTargetType(
            UserType targetType, RoleOperation operation, Permission permission, boolean allowed) {
        UUID profileId = UUID.randomUUID();
        UUID roleId = UUID.randomUUID();
        App app = app();
        Set<AppRole> currentRoles = operation == RoleOperation.REMOVE ? Set.of(role(roleId, app)) : Set.of();
        UserProfile target = UserProfile.builder().id(profileId).userType(targetType)
                .appRoles(currentRoles).build();
        AuthenticatedEntraUser actor = RbacTestActors.actorWith(permission);
        authenticate();
        when(profileRepository.findRoleManagementProfile(profileId)).thenReturn(Optional.of(target));

        AssignAppRolesCommand assign = new AssignAppRolesCommand(profileId, Set.of(roleId));
        RemoveAppRolesCommand remove = new RemoveAppRolesCommand(profileId, null, Set.of(roleId));
        Runnable invoke = operation == RoleOperation.ASSIGN
                ? () -> handler.handle(assign, actor) : () -> removeHandler.handle(remove, actor);
        if (allowed) {
            invoke.run();
            if (operation == RoleOperation.ASSIGN) {
                verify(mutationService).assign(assign, actor);
            } else {
                verify(mutationService).remove(remove, actor);
            }
        } else {
            assertThatThrownBy(invoke::run).isInstanceOf(AccessDeniedException.class);
            verifyNoInteractions(mutationService);
        }
    }

    @ParameterizedTest(name = "{0} update {1} with {2}, {3}: allowed={4}")
    @CsvSource({
        "INTERNAL, ADD_ONLY, ASSIGN_INTERNAL_USER_ROLES, , true",
        "INTERNAL, ADD_ONLY, REMOVE_INTERNAL_USER_ROLES, , false",
        "INTERNAL, ADD_ONLY, ASSIGN_EXTERNAL_USER_ROLES, , false",
        "INTERNAL, REMOVE_ONLY, REMOVE_INTERNAL_USER_ROLES, , true",
        "INTERNAL, REMOVE_ONLY, ASSIGN_INTERNAL_USER_ROLES, , false",
        "INTERNAL, REMOVE_ONLY, REMOVE_EXTERNAL_USER_ROLES, , false",
        "INTERNAL, BOTH, ASSIGN_INTERNAL_USER_ROLES, REMOVE_INTERNAL_USER_ROLES, true",
        "INTERNAL, BOTH, ASSIGN_INTERNAL_USER_ROLES, , false",
        "INTERNAL, BOTH, REMOVE_INTERNAL_USER_ROLES, , false",
        "INTERNAL, BOTH, ASSIGN_EXTERNAL_USER_ROLES, REMOVE_EXTERNAL_USER_ROLES, false",
        "EXTERNAL, ADD_ONLY, ASSIGN_EXTERNAL_USER_ROLES, , true",
        "EXTERNAL, ADD_ONLY, REMOVE_EXTERNAL_USER_ROLES, , false",
        "EXTERNAL, ADD_ONLY, ASSIGN_INTERNAL_USER_ROLES, , false",
        "EXTERNAL, REMOVE_ONLY, REMOVE_EXTERNAL_USER_ROLES, , true",
        "EXTERNAL, REMOVE_ONLY, ASSIGN_EXTERNAL_USER_ROLES, , false",
        "EXTERNAL, REMOVE_ONLY, REMOVE_INTERNAL_USER_ROLES, , false",
        "EXTERNAL, BOTH, ASSIGN_EXTERNAL_USER_ROLES, REMOVE_EXTERNAL_USER_ROLES, true",
        "EXTERNAL, BOTH, ASSIGN_EXTERNAL_USER_ROLES, , false",
        "EXTERNAL, BOTH, REMOVE_EXTERNAL_USER_ROLES, , false",
        "EXTERNAL, BOTH, ASSIGN_INTERNAL_USER_ROLES, REMOVE_INTERNAL_USER_ROLES, false"
    })
    void updateRequiresOnlyPermissionsForActualDelta(UserType targetType, UpdateDelta delta,
            Permission first, Permission second, boolean allowed) {
        UUID profileId = UUID.randomUUID();
        UUID oldRoleId = UUID.randomUUID();
        UUID newRoleId = UUID.randomUUID();
        App app = app();
        Set<AppRole> current = delta == UpdateDelta.ADD_ONLY ? Set.of() : Set.of(role(oldRoleId, app));
        Set<UUID> desired = delta == UpdateDelta.REMOVE_ONLY ? Set.of() : Set.of(newRoleId);
        UserProfile target = UserProfile.builder().id(profileId).userType(targetType).appRoles(current).build();
        AuthenticatedEntraUser actor = second == null
                ? RbacTestActors.actorWith(first) : RbacTestActors.actorWith(first, second);
        UpdateAppRolesCommand command = new UpdateAppRolesCommand(profileId, Map.of(app.getId(), desired));
        authenticate();
        when(profileRepository.findRoleManagementProfile(profileId)).thenReturn(Optional.of(target));

        if (allowed) {
            updateHandler.handle(command, actor);
            verify(mutationService).update(command, actor);
        } else {
            assertThatThrownBy(() -> updateHandler.handle(command, actor)).isInstanceOf(AccessDeniedException.class);
            verifyNoInteractions(mutationService);
        }
    }

    @ParameterizedTest(name = "{0} external actor, same firm={1}")
    @CsvSource({
        "ASSIGN, true", "ASSIGN, false",
        "REMOVE, true", "REMOVE, false",
        "UPDATE, true", "UPDATE, false"
    })
    void externalFirmScopeIsEnforcedIndependentlyOfPermissions(RoleOperation operation, boolean sameFirm) {
        UUID profileId = UUID.randomUUID();
        UUID firmId = UUID.randomUUID();
        UUID oldRoleId = UUID.randomUUID();
        UUID newRoleId = UUID.randomUUID();
        App app = app();
        Set<AppRole> current = operation == RoleOperation.ASSIGN ? Set.of() : Set.of(role(oldRoleId, app));
        UserProfile target = UserProfile.builder().id(profileId).userType(UserType.EXTERNAL)
                .firm(Firm.builder().id(firmId).build()).appRoles(current).build();
        AuthenticatedEntraUser actor = RbacTestActors.externalActorWith(sameFirm ? firmId : UUID.randomUUID(),
                Permission.ASSIGN_EXTERNAL_USER_ROLES, Permission.REMOVE_EXTERNAL_USER_ROLES);
        AssignAppRolesCommand assign = new AssignAppRolesCommand(profileId, Set.of(newRoleId));
        RemoveAppRolesCommand remove = new RemoveAppRolesCommand(profileId, null, Set.of(oldRoleId));
        UpdateAppRolesCommand update = new UpdateAppRolesCommand(profileId, Map.of(app.getId(), Set.of(newRoleId)));
        authenticate();
        when(profileRepository.findRoleManagementProfile(profileId)).thenReturn(Optional.of(target));

        Runnable invoke = switch (operation) {
            case ASSIGN -> () -> handler.handle(assign, actor);
            case REMOVE -> () -> removeHandler.handle(remove, actor);
            case UPDATE -> () -> updateHandler.handle(update, actor);
        };
        if (sameFirm) {
            invoke.run();
            switch (operation) {
                case ASSIGN -> verify(mutationService).assign(assign, actor);
                case REMOVE -> verify(mutationService).remove(remove, actor);
                case UPDATE -> verify(mutationService).update(update, actor);
                default -> throw new IllegalStateException("Unsupported operation");
            }
        } else {
            assertThatThrownBy(invoke::run).isInstanceOf(AccessDeniedException.class);
            verifyNoInteractions(mutationService);
        }
    }

    private void authenticate() {
        SecurityContextHolder.getContext().setAuthentication(
                new TestingAuthenticationToken("actor", null, "SCOPE_user_data.admin"));
    }

    private App app() {
        return App.builder().id(UUID.randomUUID()).name("Application").ordinal(1).appType(AppType.LAA).build();
    }

    private AppRole role(UUID id, App app) {
        return AppRole.builder().id(id).app(app).name("Role").ordinal(1).build();
    }

    private enum RoleOperation {
        ASSIGN, REMOVE, UPDATE
    }

    private enum UpdateDelta {
        ADD_ONLY, REMOVE_ONLY, BOTH
    }

    private AuthenticatedAppRole actorRole(boolean authzRole, Permission permission) {
        return new AuthenticatedAppRole(UUID.randomUUID(), "Role", 0, "ROLE", false, null, null,
                "Role", authzRole, null, Set.of(permission));
    }

    @Configuration(proxyBeanMethods = false)
    @EnableMethodSecurity(proxyTargetClass = true)
    @Import({RbacMethodSecurityConfig.class, AssignAppRolesHandler.class, RemoveAppRolesHandler.class,
             UpdateAppRolesHandler.class,
             RoleManagementPermissionPolicy.class, RoleManagementPolicyInputResolver.class,
             ProviderAdminProfileFirmScopePolicy.class})
    static class Config {
        @Bean
        AppRoleMutationService appRoleMutationService() {
            return org.mockito.Mockito.mock(AppRoleMutationService.class);
        }

        @Bean
        RoleMutationCompletionService roleMutationCompletionService() {
            return org.mockito.Mockito.mock(RoleMutationCompletionService.class);
        }

        @Bean
        UserProfileCommandRepository profileRepository() {
            return org.mockito.Mockito.mock(UserProfileCommandRepository.class);
        }

        @Bean
        UserCommandService userCommandService() {
            return org.mockito.Mockito.mock(UserCommandService.class);
        }
    }
}
