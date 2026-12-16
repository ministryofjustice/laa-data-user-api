package uk.gov.justice.laa.datauserapi.application.command.handler;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.reset;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import java.util.List;
import java.util.Set;
import java.util.UUID;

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

import uk.gov.justice.laa.datauserapi.application.command.app.ReorderAppsCommand;
import uk.gov.justice.laa.datauserapi.application.command.app.UpdateAppCommand;
import uk.gov.justice.laa.datauserapi.application.command.model.AppOrdinal;
import uk.gov.justice.laa.datauserapi.application.command.policy.InternalActorOnlyPolicy;
import uk.gov.justice.laa.datauserapi.application.command.service.AppMetadataService;
import uk.gov.justice.laa.datauserapi.contracts.domain.UserType;
import uk.gov.justice.laa.datauserapi.contracts.response.CommandResult;
import uk.gov.justice.laa.datauserapi.dto.AuthenticatedAppRole;
import uk.gov.justice.laa.datauserapi.dto.AuthenticatedEntraUser;
import uk.gov.justice.laa.datauserapi.dto.AuthenticatedUserProfile;
import uk.gov.justice.laa.datauserapi.model.Permission;
import uk.gov.justice.laa.datauserapi.security.rbac.RbacMethodSecurityConfig;

/**
 * Proves both app metadata commands require {@code EDIT_LAA_APP_METADATA} through the real Spring proxies:
 * the service is a mock, so removing the requirement from a command would let the denied cases reach it.
 */
@SpringJUnitConfig(AppMetadataAuthorizationIntegrationTest.TestConfig.class)
class AppMetadataAuthorizationIntegrationTest {

    private static final UUID APP_ID = UUID.randomUUID();

    @Configuration
    @EnableMethodSecurity(proxyTargetClass = true)
    @EnableTransactionManagement(proxyTargetClass = true)
    @Import({RbacMethodSecurityConfig.class, UpdateAppHandler.class, ReorderAppsHandler.class,
             InternalActorOnlyPolicy.class})
    static class TestConfig {
        @Bean
        PlatformTransactionManager transactionManager() {
            return mock(PlatformTransactionManager.class);
        }

        @Bean
        AppMetadataService appMetadataService() {
            return mock(AppMetadataService.class);
        }
    }

    @Autowired
    private UpdateAppHandler updateAppHandler;
    @Autowired
    private ReorderAppsHandler reorderAppsHandler;
    @Autowired
    private AppMetadataService service;

    @BeforeEach
    void setUp() {
        reset(service);
    }

    @Test
    void actorWithTheMetadataPermissionReachesTheService() {
        UpdateAppCommand updateCommand = UpdateAppCommand.builder().appId(APP_ID).build();
        AuthenticatedEntraUser permitted = actor(Permission.EDIT_LAA_APP_METADATA);
        CommandResult result = CommandResult.success("Updated app " + APP_ID);
        when(service.updateApp(updateCommand, permitted)).thenReturn(result);

        assertThat(updateAppHandler.handle(updateCommand, permitted)).isSameAs(result);
    }

    @Test
    void actorWithoutTheMetadataPermissionIsDeniedOnEveryEndpointBeforeTheServiceRuns() {
        AuthenticatedEntraUser other = actor(Permission.VIEW_LAA_APP_METADATA);
        UpdateAppCommand updateCommand = UpdateAppCommand.builder().appId(APP_ID).build();
        ReorderAppsCommand reorderCommand = ReorderAppsCommand.builder()
                .appOrdinals(List.of(new AppOrdinal(APP_ID, 0))).build();

        assertDenied(() -> updateAppHandler.handle(updateCommand, other));
        assertDenied(() -> reorderAppsHandler.handle(reorderCommand, other));
        assertDenied(() -> updateAppHandler.handle(updateCommand, AuthenticatedEntraUser.builder()
                .entraOid("oid").build()));

        verifyNoInteractions(service);
    }

    @Test
    void permittedActorReachesEveryHandlersService() {
        AuthenticatedEntraUser permitted = actor(Permission.EDIT_LAA_APP_METADATA);
        UpdateAppCommand updateCommand = UpdateAppCommand.builder().appId(APP_ID).build();
        ReorderAppsCommand reorderCommand = ReorderAppsCommand.builder()
                .appOrdinals(List.of(new AppOrdinal(APP_ID, 0))).build();

        updateAppHandler.handle(updateCommand, permitted);
        reorderAppsHandler.handle(reorderCommand, permitted);

        verify(service).updateApp(updateCommand, permitted);
        verify(service).reorderApps(reorderCommand, permitted);
    }

    private static void assertDenied(ThrowingCallable call) {
        assertThatThrownBy(call).isInstanceOf(AuthorizationDeniedException.class);
    }

    private static AuthenticatedEntraUser actor(Permission... permissions) {
        AuthenticatedAppRole role = new AuthenticatedAppRole(UUID.randomUUID(), "Role", 1, "ROLE", false, null,
                null, "Role", true, null, Set.of(permissions));
        AuthenticatedUserProfile profile = AuthenticatedUserProfile.builder()
                .id(UUID.randomUUID())
                .activeProfile(true)
                .userType(UserType.INTERNAL)
                .appRoles(Set.of(role))
                .build();
        return AuthenticatedEntraUser.builder()
                .entraOid(UUID.randomUUID().toString())
                .active(true)
                .activeProfile(profile)
                .build();
    }
}
