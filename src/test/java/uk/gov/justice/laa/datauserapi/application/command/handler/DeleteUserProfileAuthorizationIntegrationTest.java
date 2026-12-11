package uk.gov.justice.laa.datauserapi.application.command.handler;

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
import uk.gov.justice.laa.datauserapi.application.command.policy.DeleteUserProfileAuthorizationPolicy;
import uk.gov.justice.laa.datauserapi.application.command.service.DeleteUserProfilePolicyInputResolver;
import uk.gov.justice.laa.datauserapi.application.command.service.DeleteUserProfileService;
import uk.gov.justice.laa.datauserapi.application.command.shared.repository.UserProfileCommandRepository;
import uk.gov.justice.laa.datauserapi.application.command.userprofile.DeleteUserProfileCommand;
import uk.gov.justice.laa.datauserapi.contracts.domain.UserType;
import uk.gov.justice.laa.datauserapi.contracts.response.CommandResult;
import uk.gov.justice.laa.datauserapi.dto.AuthenticatedAppRole;
import uk.gov.justice.laa.datauserapi.dto.AuthenticatedEntraUser;
import uk.gov.justice.laa.datauserapi.dto.AuthenticatedUserProfile;
import uk.gov.justice.laa.datauserapi.entity.EntraUser;
import uk.gov.justice.laa.datauserapi.entity.Firm;
import uk.gov.justice.laa.datauserapi.entity.UserProfile;
import uk.gov.justice.laa.datauserapi.model.Permission;
import uk.gov.justice.laa.datauserapi.security.rbac.RbacMethodSecurityConfig;

import java.util.Optional;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.reset;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.mockito.ArgumentMatchers.any;

@SpringJUnitConfig(DeleteUserProfileAuthorizationIntegrationTest.Config.class)
class DeleteUserProfileAuthorizationIntegrationTest {

    private static final UUID USER_ID = UUID.randomUUID();
    private static final UUID PROFILE_ID = UUID.randomUUID();
    private static final UUID FIRM_ID = UUID.randomUUID();
    private static final DeleteUserProfileCommand COMMAND = new DeleteUserProfileCommand(USER_ID, PROFILE_ID);

    @Configuration
    @EnableMethodSecurity(proxyTargetClass = true)
    @EnableTransactionManagement(proxyTargetClass = true)
    @Import({RbacMethodSecurityConfig.class, DeleteUserProfileAuthorizationPolicy.class,
        DeleteUserProfilePolicyInputResolver.class, DeleteUserProfileHandler.class})
    static class Config {
        @Bean
        UserProfileCommandRepository repository() {
            return mock(UserProfileCommandRepository.class);
        }

        @Bean
        PlatformTransactionManager transactionManager() {
            return mock(PlatformTransactionManager.class);
        }

        @Bean
        DeleteUserProfileService service() {
            return mock(DeleteUserProfileService.class);
        }
    }

    @Autowired private DeleteUserProfileHandler handler;
    @Autowired private UserProfileCommandRepository repository;
    @Autowired private DeleteUserProfileService service;

    @BeforeEach
    void setUp() {
        reset(repository);
        reset(service);
    }

    @Test
    void permitsInternalActorWithInternalDelegation() {
        stubProfile(USER_ID, UserType.EXTERNAL, FIRM_ID);
        when(service.delete(any(), any())).thenReturn(CommandResult.success("accepted"));
        assertThat(handler.handle(COMMAND, actor(UserType.INTERNAL, null,
                Permission.DELEGATE_EXTERNAL_USER_ACCESS_INTERNAL)).success()).isTrue();
    }

    @Test
    void permitsExternalActorWithDelegationInTheSameFirm() {
        stubProfile(USER_ID, UserType.EXTERNAL, FIRM_ID);
        when(service.delete(any(), any())).thenReturn(CommandResult.success("accepted"));
        assertThat(handler.handle(COMMAND, actor(UserType.EXTERNAL, FIRM_ID,
                Permission.DELEGATE_EXTERNAL_USER_ACCESS)).success()).isTrue();
    }

    @Test
    void deniesExternalActorInAnotherFirm() {
        stubProfile(USER_ID, UserType.EXTERNAL, FIRM_ID);
        assertDenied(actor(UserType.EXTERNAL, UUID.randomUUID(), Permission.DELEGATE_EXTERNAL_USER_ACCESS));
    }

    @Test
    void deniesPermissionForTheWrongActorType() {
        stubProfile(USER_ID, UserType.EXTERNAL, FIRM_ID);
        assertDenied(actor(UserType.INTERNAL, null, Permission.DELEGATE_EXTERNAL_USER_ACCESS));
        assertDenied(actor(UserType.EXTERNAL, FIRM_ID, Permission.DELEGATE_EXTERNAL_USER_ACCESS_INTERNAL));
    }

    @Test
    void deniesMissingMismatchedAndInternalProfiles() {
        AuthenticatedEntraUser actor = actor(UserType.INTERNAL, null, Permission.DELEGATE_EXTERNAL_USER_ACCESS_INTERNAL);
        assertDenied(actor);
        stubProfile(UUID.randomUUID(), UserType.EXTERNAL, FIRM_ID);
        assertDenied(actor);
        stubProfile(USER_ID, UserType.INTERNAL, null);
        assertDenied(actor);
    }

    private void assertDenied(AuthenticatedEntraUser actor) {
        assertThatThrownBy(() -> handler.handle(COMMAND, actor)).isInstanceOf(AuthorizationDeniedException.class);
        verifyNoInteractions(service);
    }

    private void stubProfile(UUID userOid, UserType type, UUID firmId) {
        UserProfile profile = UserProfile.builder()
                .id(PROFILE_ID)
                .entraUser(EntraUser.builder().entraOid(userOid.toString()).build())
                .userType(type)
                .firm(firmId == null ? null : Firm.builder().id(firmId).build())
                .build();
        when(repository.findForDeleteProfileAuthorization(PROFILE_ID)).thenReturn(Optional.of(profile));
    }

    private static AuthenticatedEntraUser actor(UserType type, UUID firmId, Permission permission) {
        AuthenticatedAppRole role = new AuthenticatedAppRole(UUID.randomUUID(), "delegate", 0, "delegate",
                false, null, null, "delegate", true, null, Set.of(permission));
        AuthenticatedUserProfile profile = AuthenticatedUserProfile.builder()
                .id(UUID.randomUUID()).activeProfile(true).userType(type).firmId(firmId).appRoles(Set.of(role)).build();
        return AuthenticatedEntraUser.builder().id(UUID.randomUUID()).entraOid(UUID.randomUUID().toString())
                .activeProfile(profile).userProfiles(Set.of(profile)).build();
    }
}
