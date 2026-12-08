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
import uk.gov.justice.laa.datauserapi.application.command.policy.ProviderAdminFirmScopePolicy;
import uk.gov.justice.laa.datauserapi.application.command.service.CreateUserProfileService;
import uk.gov.justice.laa.datauserapi.application.command.service.UserCommandService;
import uk.gov.justice.laa.datauserapi.application.command.userprofile.CreateUserProfileCommand;
import uk.gov.justice.laa.datauserapi.contracts.domain.UserType;
import uk.gov.justice.laa.datauserapi.contracts.response.CreateUserProfileResult;
import uk.gov.justice.laa.datauserapi.dto.AuthenticatedAppRole;
import uk.gov.justice.laa.datauserapi.dto.AuthenticatedEntraUser;
import uk.gov.justice.laa.datauserapi.dto.AuthenticatedUserProfile;
import uk.gov.justice.laa.datauserapi.model.Permission;
import uk.gov.justice.laa.datauserapi.security.rbac.PolicyAuthorizationDenial;
import uk.gov.justice.laa.datauserapi.security.rbac.PolicyDenialReason;
import uk.gov.justice.laa.datauserapi.security.rbac.RbacMethodSecurityConfig;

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
        CreateUserProfileAuthorizationPolicy.class, ProviderAdminFirmScopePolicy.class})
    static class TestConfig {
        @Bean
        UserCommandService userCommandService() {
            UserCommandService userCommandService = mock(UserCommandService.class);
            when(userCommandService.isMultiFirmUser(any())).thenReturn(true);
            return userCommandService;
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

    @BeforeEach
    void setUp() {
        reset(service);
        clearInvocations(userCommandService);
    }

    @Test
    void internalActorWithInternalDelegationPermissionIsAuthorisedBySpringProxy() {
        AuthenticatedEntraUser actor = actor(UserType.INTERNAL, null,
                Permission.DELEGATE_EXTERNAL_USER_ACCESS_INTERNAL);
        CreateUserProfileCommand command = command();
        CreateUserProfileResult expected = CreateUserProfileResult.created(UUID.randomUUID());
        when(service.create(command, actor)).thenReturn(expected);

        assertThat(handler.handle(command, actor)).isSameAs(expected);
        verify(service).create(command, actor);
    }

    @Test
    void externalActorCanCreateInOwnFirmForMultiFirmTargetDespiteGlobalFirmScopePolicy() {
        AuthenticatedEntraUser actor = actor(UserType.EXTERNAL, FIRM_ID,
                Permission.DELEGATE_EXTERNAL_USER_ACCESS);
        CreateUserProfileCommand command = command();
        when(service.create(command, actor)).thenReturn(CreateUserProfileResult.created(UUID.randomUUID()));

        handler.handle(command, actor);

        verify(userCommandService, never()).isMultiFirmUser(any());
        verify(service).create(command, actor);
    }

    @Test
    void externalActorCanCreateInOwnFirm() {
        AuthenticatedEntraUser actor = actor(UserType.EXTERNAL, FIRM_ID,
                Permission.DELEGATE_EXTERNAL_USER_ACCESS);
        CreateUserProfileCommand command = command();
        when(service.create(command, actor)).thenReturn(CreateUserProfileResult.created(UUID.randomUUID()));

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

        assertDenied(PolicyDenialReason.POLICY_DENIED, () -> handler.handle(
                new CreateUserProfileCommand(null, FIRM_ID, false, null, null), internalActor));
        assertDenied(PolicyDenialReason.POLICY_DENIED, () -> handler.handle(
                new CreateUserProfileCommand(TARGET_USER_ID, null, false, null, null), internalActor));

        verifyNoInteractions(service);
    }

    private static CreateUserProfileCommand command() {
        return new CreateUserProfileCommand(TARGET_USER_ID, FIRM_ID, false, null, null);
    }

    private static AuthenticatedEntraUser actor(UserType userType, UUID firmId, Permission permission) {
        AuthenticatedAppRole appRole = new AuthenticatedAppRole(UUID.randomUUID(), "delegate", 0, "delegate",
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
