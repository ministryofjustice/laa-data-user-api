package uk.gov.justice.laa.datauserapi.application.command.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.time.LocalDateTime;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import uk.gov.justice.laa.datauserapi.application.command.dto.CcmsRoleChangeRequest;
import uk.gov.justice.laa.datauserapi.application.command.mapper.CcmsSyncProfileMapper;
import uk.gov.justice.laa.datauserapi.application.command.shared.repository.AppCommandRepository;
import uk.gov.justice.laa.datauserapi.application.command.shared.repository.UserProfileCommandRepository;
import uk.gov.justice.laa.datauserapi.contracts.domain.UserType;
import uk.gov.justice.laa.datauserapi.entity.App;
import uk.gov.justice.laa.datauserapi.entity.AppRole;
import uk.gov.justice.laa.datauserapi.entity.EntraUser;
import uk.gov.justice.laa.datauserapi.entity.UserProfile;
import uk.gov.justice.laa.datauserapi.exception.CcmsSyncException;

class CcmsRoleChangePersistenceServiceTest {
    private final UserProfileCommandRepository profiles = mock(UserProfileCommandRepository.class);
    private final AppCommandRepository apps = mock(AppCommandRepository.class);
    private final CcmsRoleChangePersistenceService service =
            new CcmsRoleChangePersistenceService(profiles, apps, new CcmsSyncProfileMapper());
    private final UUID profileId = UUID.randomUUID();
    private final UUID appId = UUID.randomUUID();
    private final CcmsRoleChangeRequest request =
            new CcmsRoleChangeRequest(profileId, Set.of(appId), LocalDateTime.now(), true);

    @Test
    void loadsEmptyDesiredRolesForRemovedFinalApplication() {
        UserProfile profile = UserProfile.builder().id(profileId).legacyUserId(UUID.randomUUID())
                .userType(UserType.INTERNAL).entraUser(EntraUser.builder().entraOid("user").build())
                .appRoles(Set.of()).build();
        when(profiles.findCcmsSyncProfile(profileId)).thenReturn(Optional.of(profile));
        when(apps.findAllById(Set.of(appId))).thenReturn(java.util.List.of(
                App.builder().id(appId).entraOid("application").build()));

        var snapshot = service.load(request).orElseThrow();

        assertThat(snapshot.desiredRolesByApplication()).containsOnlyKeys("application")
                .containsEntry("application", Set.of());
    }

    @Test
    void missingChangedApplicationIsReportedAsInvalid() {
        UserProfile profile = UserProfile.builder().id(profileId).legacyUserId(UUID.randomUUID())
                .userType(UserType.INTERNAL).entraUser(EntraUser.builder().entraOid("user").build())
                .appRoles(Set.of()).build();
        when(profiles.findCcmsSyncProfile(profileId)).thenReturn(Optional.of(profile));
        when(apps.findAllById(Set.of(appId))).thenReturn(java.util.List.of());

        assertThatThrownBy(() -> service.load(request)).isInstanceOf(CcmsSyncException.class);
    }

    @Test
    void removalNotifiesOnlyChangedApplicationEvenWhenOtherLegacyRolesRemain() {
        UUID otherAppId = UUID.randomUUID();
        App otherApp = App.builder().id(otherAppId).entraOid("other-app").build();
        AppRole otherRole = AppRole.builder().id(UUID.randomUUID()).app(otherApp)
                .legacySync(true).roleIdentifier("other-role").build();
        UserProfile profile = UserProfile.builder().id(profileId).legacyUserId(UUID.randomUUID())
                .userType(UserType.INTERNAL).entraUser(EntraUser.builder().entraOid("user").build())
                .appRoles(Set.of(otherRole)).build();
        when(profiles.findCcmsSyncProfile(profileId)).thenReturn(Optional.of(profile));
        when(apps.findAllById(Set.of(appId))).thenReturn(java.util.List.of(
                App.builder().id(appId).entraOid("removed-app").build()));

        var snapshot = service.load(request).orElseThrow();

        assertThat(snapshot.desiredRolesByApplication()).containsOnlyKeys("removed-app")
                .containsEntry("removed-app", Set.of());
        assertThat(snapshot.profile().rolesByApplication()).containsEntry("other-app", Set.of("other-role"));
    }
}
