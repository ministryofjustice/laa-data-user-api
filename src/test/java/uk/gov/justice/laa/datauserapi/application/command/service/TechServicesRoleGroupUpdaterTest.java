package uk.gov.justice.laa.datauserapi.application.command.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.net.SocketTimeoutException;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import uk.gov.justice.laa.datauserapi.application.command.shared.repository.AppRoleCommandRepository;
import uk.gov.justice.laa.datauserapi.client.ts.TechServicesClient;
import uk.gov.justice.laa.datauserapi.entity.App;
import uk.gov.justice.laa.datauserapi.entity.AppRole;
import uk.gov.justice.laa.datauserapi.entity.EntraUser;
import uk.gov.justice.laa.datauserapi.exception.RoleManagementDownstreamException;
import uk.gov.justice.laa.datauserapi.exception.TechServicesClientException;
import uk.gov.justice.laa.datauserapi.exception.TechServicesTransportException;
import uk.gov.justice.laa.datauserapi.model.AppType;

@ExtendWith(MockitoExtension.class)
class TechServicesRoleGroupUpdaterTest {
    @Mock
    private AppRoleCommandRepository roleRepository;
    @Mock
    private TechServicesClient techServicesClient;

    @Test
    void updatesTechServicesEvenWhenGroupIsStillAssignedOnAnotherProfile() {
        TechServicesRoleGroupUpdater updater = new TechServicesRoleGroupUpdater(roleRepository, techServicesClient);
        UUID accountId = UUID.randomUUID();
        UUID profileId = UUID.randomUUID();
        AppRole sharedRole = role("still-assigned-group");
        when(roleRepository.findRolesAcrossUserProfiles(accountId, profileId)).thenReturn(List.of(sharedRole));

        updater.updateForRoleChange(EntraUser.builder().id(accountId).entraOid("user-oid").build(),
                profileId, Set.of());

        verify(techServicesClient).updateUserSecurityGroups("user-oid", Set.of("still-assigned-group"));
    }

    @Test
    void filtersByRoleAuthorisationFlagAcrossUpdatedAndOtherProfiles() {
        TechServicesRoleGroupUpdater updater = new TechServicesRoleGroupUpdater(roleRepository, techServicesClient);
        UUID accountId = UUID.randomUUID();
        UUID profileId = UUID.randomUUID();
        AppRole otherNonAuthz = role("other-included", AppType.AUTHZ, false);
        AppRole otherAuthz = role("other-excluded", AppType.LAA, true);
        AppRole updatedNonAuthz = role("updated-included", AppType.AUTHZ, false);
        AppRole updatedAuthz = role("updated-excluded", AppType.LAA, true);
        when(roleRepository.findRolesAcrossUserProfiles(accountId, profileId))
                .thenReturn(List.of(otherNonAuthz, otherAuthz));

        updater.updateForRoleChange(EntraUser.builder().id(accountId).entraOid("user-oid").build(),
                profileId, Set.of(updatedNonAuthz, updatedAuthz));

        verify(techServicesClient).updateUserSecurityGroups("user-oid", Set.of("other-included", "updated-included"));
    }

    @Test
    void mapsDownstreamHttpErrorsAndTimeoutsToGatewayStatuses() {
        assertStatus(HttpStatus.BAD_GATEWAY, new TechServicesClientException(
                ResponseEntity.status(HttpStatus.BAD_REQUEST).build()));
        assertStatus(HttpStatus.SERVICE_UNAVAILABLE, new TechServicesClientException(
                ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE).build()));
        assertStatus(HttpStatus.BAD_GATEWAY, new TechServicesClientException(
                ResponseEntity.status(HttpStatus.BAD_GATEWAY).build()));
        assertStatus(HttpStatus.GATEWAY_TIMEOUT, new TechServicesClientException(
                ResponseEntity.status(HttpStatus.GATEWAY_TIMEOUT).build()));
        assertStatus(HttpStatus.SERVICE_UNAVAILABLE, new TechServicesClientException(
                ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR).build()));
        assertStatus(HttpStatus.GATEWAY_TIMEOUT,
                new TechServicesTransportException("timeout", new SocketTimeoutException()));
    }

    private void assertStatus(HttpStatus expected, TechServicesClientException exception) {
        UUID accountId = UUID.randomUUID();
        UUID profileId = UUID.randomUUID();
        AppRole updatedRole = role("new-group");
        when(roleRepository.findRolesAcrossUserProfiles(accountId, profileId)).thenReturn(List.of());
        doThrow(exception).when(techServicesClient).updateUserSecurityGroups("user-oid", Set.of("new-group"));
        TechServicesRoleGroupUpdater updater = new TechServicesRoleGroupUpdater(roleRepository, techServicesClient);

        assertThatThrownBy(() -> updater.updateForRoleChange(
                EntraUser.builder().id(accountId).entraOid("user-oid").build(), profileId, Set.of(updatedRole)))
                .isInstanceOfSatisfying(RoleManagementDownstreamException.class,
                        failure -> assertThat(failure.status()).isEqualTo(expected));
    }

    private AppRole role(String group) {
        return role(group, AppType.LAA, false);
    }

    private AppRole role(String group, AppType appType, boolean authzRole) {
        App app = App.builder().id(UUID.randomUUID()).name("Application").ordinal(1)
                .appType(appType).securityGroupOid(group).build();
        return AppRole.builder().id(UUID.randomUUID()).name("Role").ordinal(1).roleIdentifier("ROLE")
                .description("Role description").app(app).authzRole(authzRole).build();
    }
}
