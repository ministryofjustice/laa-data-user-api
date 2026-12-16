package uk.gov.justice.laa.datauserapi.application.command.handler;

import org.assertj.core.api.ThrowableAssert.ThrowingCallable;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;
import org.springframework.security.authorization.AuthorizationDeniedException;
import org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity;
import org.springframework.test.context.junit.jupiter.SpringJUnitConfig;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.EnableTransactionManagement;
import uk.gov.justice.laa.datauserapi.application.command.policy.CreateUserProfileAuthorizationPolicy;
import uk.gov.justice.laa.datauserapi.application.command.policy.CreateUserProfileRoleAssignmentPolicy;
import uk.gov.justice.laa.datauserapi.application.command.policy.ProviderAdminFirmScopePolicy;
import uk.gov.justice.laa.datauserapi.application.command.service.CreateUserProfileService;
import uk.gov.justice.laa.datauserapi.application.command.service.CreateUserProfileRoleAssignmentPolicyInputResolver;
import uk.gov.justice.laa.datauserapi.application.command.service.UserCommandService;
import uk.gov.justice.laa.datauserapi.application.command.shared.repository.AppRoleCommandRepository;
import uk.gov.justice.laa.datauserapi.entity.App;
import uk.gov.justice.laa.datauserapi.entity.AppRole;
import uk.gov.justice.laa.datauserapi.entity.RoleAssignment;
import uk.gov.justice.laa.datauserapi.application.command.userprofile.CreateUserProfileCommand;
import uk.gov.justice.laa.datauserapi.contracts.domain.UserType;
import uk.gov.justice.laa.datauserapi.contracts.response.CreateUserProfileResponse;
import uk.gov.justice.laa.datauserapi.dto.AuthenticatedAppRole;
import uk.gov.justice.laa.datauserapi.dto.AuthenticatedEntraUser;
import uk.gov.justice.laa.datauserapi.dto.AuthenticatedUserProfile;
import uk.gov.justice.laa.datauserapi.model.Permission;
import uk.gov.justice.laa.datauserapi.security.rbac.PolicyAuthorizationDenial;
import uk.gov.justice.laa.datauserapi.security.rbac.PolicyDenialReason;
import uk.gov.justice.laa.datauserapi.security.rbac.RbacMethodSecurityConfig;

import java.util.List;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.clearInvocations;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.reset;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@SpringJUnitConfig(CreateUserProfileAuthorizationIntegrationTest.TestConfig.class)
class CreateUserProfileAuthorizationIntegrationTest {

    private static final UUID TARGET_USER_ID = UUID.randomUUID();
    private static final UUID FIRM_ID = UUID.randomUUID();

    @Configuration
    @EnableMethodSecurity(proxyTargetClass = true)
    @EnableTransactionManagement(proxyTargetClass = true)
    @Import({RbacMethodSecurityConfig.class, CreateUserProfileHandler.class,
        CreateUserProfileAuthorizationPolicy.class, CreateUserProfileRoleAssignmentPolicy.class,
        CreateUserProfileRoleAssignmentPolicyInputResolver.class, ProviderAdminFirmScopePolicy.class})
    static class TestConfig {
        @Bean
        UserCommandService userCommandService() {
            UserCommandService userCommandService = mock(UserCommandService.class);
            when(userCommandService.isMultiFirmUser(any())).thenReturn(true);
            return userCommandService;
        }

        @Bean
        AppRoleCommandRepository appRoleCommandRepository() {
            return mock(AppRoleCommandRepository.class);
        }

        @Bean
        PlatformTransactionManager transactionManager() {
            return mock(PlatformTransactionManager.class);
        }

        @Bean
        CreateUserProfileService createUserProfileService() {
            return mock(CreateUserProfileService.class);
        }
    }

    @Autowired
    private CreateUserProfileHandler handler;

    @Autowired
    private CreateUserProfileService service;

    @Autowired
    private UserCommandService userCommandService;

    @Autowired
    private AppRoleCommandRepository appRoleRepository;

    @BeforeEach
    void setUp() {
        reset(service);
        clearInvocations(userCommandService);
        reset(appRoleRepository);
    }

    @Test
    void internalActorWithInternalDelegationPermissionIsAuthorisedBySpringProxy() {
        AuthenticatedEntraUser actor = actor(UserType.INTERNAL, null,
                Permission.DELEGATE_EXTERNAL_USER_ACCESS_INTERNAL);
        CreateUserProfileCommand command = command();
        CreateUserProfileResponse expected = CreateUserProfileResponse.created(UUID.randomUUID());
        when(service.create(command, actor)).thenReturn(expected);

        assertThat(handler.handle(command, actor)).isSameAs(expected);
        verify(service).create(command, actor);
    }

    @Test
    void externalActorCanCreateInOwnFirmForMultiFirmTargetDespiteGlobalFirmScopePolicy() {
        AuthenticatedEntraUser actor = actor(UserType.EXTERNAL, FIRM_ID,
                Permission.DELEGATE_EXTERNAL_USER_ACCESS);
        CreateUserProfileCommand command = command();
        when(service.create(command, actor)).thenReturn(CreateUserProfileResponse.created(UUID.randomUUID()));

        handler.handle(command, actor);

        verify(userCommandService, never()).isMultiFirmUser(any());
        verify(service).create(command, actor);
    }

    @Test
    void externalActorCanCreateInOwnFirm() {
        AuthenticatedEntraUser actor = actor(UserType.EXTERNAL, FIRM_ID,
                Permission.DELEGATE_EXTERNAL_USER_ACCESS);
        CreateUserProfileCommand command = command();
        when(service.create(command, actor)).thenReturn(CreateUserProfileResponse.created(UUID.randomUUID()));

        handler.handle(command, actor);

        verify(service).create(command, actor);
    }

    @Test
    void externalActorCannotCreateInAnotherFirm() {
        AuthenticatedEntraUser actor = actor(UserType.EXTERNAL, UUID.randomUUID(),
                Permission.DELEGATE_EXTERNAL_USER_ACCESS);

        assertDenied(PolicyDenialReason.TARGET_FIRM_OUTSIDE_ACTOR_FIRM,
                () -> handler.handle(command(), actor));

        verifyNoInteractions(service);
    }

    @Test
    void actorMustHoldThePermissionForTheirActorType() {
        AuthenticatedEntraUser externalActor = actor(UserType.EXTERNAL, FIRM_ID,
                Permission.DELEGATE_EXTERNAL_USER_ACCESS_INTERNAL);

        assertDenied(PolicyDenialReason.ACTOR_NOT_AUTHORISED_TO_CREATE_PROFILE,
                () -> handler.handle(command(), externalActor));

        verifyNoInteractions(service);
    }

    @Test
    void actorWithoutAnActiveProfileIsDeniedBeforeServiceRuns() {
        AuthenticatedEntraUser actor = AuthenticatedEntraUser.builder()
                .id(UUID.randomUUID())
                .entraOid(UUID.randomUUID().toString())
                .build();

        assertThatThrownBy(() -> handler.handle(command(), actor))
                .isInstanceOf(AuthorizationDeniedException.class);
        verifyNoInteractions(service);
    }

    @Test
    void commandWithMissingTargetOrFirmIsDeniedBySpringProxy() {
        AuthenticatedEntraUser internalActor = actor(UserType.INTERNAL, null,
                Permission.DELEGATE_EXTERNAL_USER_ACCESS_INTERNAL);

        assertDenied(PolicyDenialReason.TARGET_USER_OR_FIRM_MISSING, () -> handler.handle(
                new CreateUserProfileCommand(null, FIRM_ID, false, null, null), internalActor));
        assertDenied(PolicyDenialReason.TARGET_USER_OR_FIRM_MISSING, () -> handler.handle(
                new CreateUserProfileCommand(TARGET_USER_ID, null, false, null, null), internalActor));

        verifyNoInteractions(service);
    }

    @Test
    void actorHoldingTheAssigningRoleCanAssignRestrictedRole() {
        UUID assigningRoleId = UUID.randomUUID();
        AppRole requested = role(true);
        stubRestriction(requested, role(assigningRoleId, true));
        AuthenticatedEntraUser actor = actor(UserType.INTERNAL, null,
                Permission.DELEGATE_EXTERNAL_USER_ACCESS_INTERNAL, assigningRoleId);
        CreateUserProfileCommand command = commandWithRole(requested.getId());
        when(service.create(command, actor)).thenReturn(CreateUserProfileResponse.created(UUID.randomUUID()));

        handler.handle(command, actor);

        verify(service).create(command, actor);
    }

    @Test
    void actorWithoutTheAssigningRoleIsDeniedBeforeTheServiceRuns() {
        AppRole requested = role(true);
        stubRestriction(requested, role(true));
        AuthenticatedEntraUser actor = actor(UserType.INTERNAL, null,
                Permission.DELEGATE_EXTERNAL_USER_ACCESS_INTERNAL);

        assertDenied(PolicyDenialReason.ROLE_ASSIGNMENT_NOT_PERMITTED,
                () -> handler.handle(commandWithRole(requested.getId()), actor));

        verifyNoInteractions(service);
    }

    @Test
    void restrictedRoleWhoseOnlyAssigningRoleIsInDisabledAppIsDenied() {
        UUID assigningRoleId = UUID.randomUUID();
        AppRole requested = role(true);
        stubRestriction(requested, role(assigningRoleId, false));
        AuthenticatedEntraUser actor = actor(UserType.INTERNAL, null,
                Permission.DELEGATE_EXTERNAL_USER_ACCESS_INTERNAL, assigningRoleId);

        assertDenied(PolicyDenialReason.ROLE_ASSIGNMENT_NOT_PERMITTED,
                () -> handler.handle(commandWithRole(requested.getId()), actor));

        verifyNoInteractions(service);
    }

    private void stubRestriction(AppRole requested, AppRole assigning) {
        RoleAssignment restriction = RoleAssignment.builder().assignableRole(requested).assigningRole(assigning).build();
        when(appRoleRepository.findAssignmentRestrictionsByAssignableRoleIds(Set.of(requested.getId())))
                .thenReturn(List.of(restriction));
    }

    private static CreateUserProfileCommand commandWithRole(UUID roleId) {
        return new CreateUserProfileCommand(TARGET_USER_ID, FIRM_ID, false, List.of(roleId), null);
    }

    private static AppRole role(boolean appEnabled) {
        return role(UUID.randomUUID(), appEnabled);
    }

    private static AppRole role(UUID id, boolean appEnabled) {
        App app = App.builder().id(UUID.randomUUID()).enabled(appEnabled).build();
        return AppRole.builder().id(id).app(app).build();
    }

    private static CreateUserProfileCommand command() {
        return new CreateUserProfileCommand(TARGET_USER_ID, FIRM_ID, false, null, null);
    }

    private static AuthenticatedEntraUser actor(UserType userType, UUID firmId, Permission permission) {
        return actor(userType, firmId, permission, UUID.randomUUID());
    }

    private static AuthenticatedEntraUser actor(UserType userType, UUID firmId, Permission permission, UUID roleId) {
        AuthenticatedAppRole appRole = new AuthenticatedAppRole(roleId, "delegate", 0, "delegate",
                false, null, null, "delegate", true, null, Set.of(permission));
        AuthenticatedUserProfile profile = AuthenticatedUserProfile.builder()
                .id(UUID.randomUUID())
                .activeProfile(true)
                .userType(userType)
                .firmId(firmId)
                .appRoles(Set.of(appRole))
                .build();
        return AuthenticatedEntraUser.builder()
                .id(UUID.randomUUID())
                .entraOid(UUID.randomUUID().toString())
                .activeProfile(profile)
                .userProfiles(Set.of(profile))
                .build();
    }

    private static void assertDenied(PolicyDenialReason reason, ThrowingCallable call) {
        assertThatThrownBy(call)
                .isInstanceOfSatisfying(AuthorizationDeniedException.class, denied ->
                        assertThat(denied.getAuthorizationResult())
                                .isEqualTo(new PolicyAuthorizationDenial(reason)));
    }
}
