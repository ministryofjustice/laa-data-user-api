package uk.gov.justice.laa.datauserapi.application.command.service;

import jakarta.persistence.EntityManager;
import jakarta.persistence.LockModeType;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.context.ApplicationEventPublisher;
import uk.gov.justice.laa.datauserapi.application.command.ccms.CreatedProfileCcmsSyncEvent;
import uk.gov.justice.laa.datauserapi.application.command.shared.repository.AppRoleCommandRepository;
import uk.gov.justice.laa.datauserapi.application.command.shared.repository.EntraUserCommandRepository;
import uk.gov.justice.laa.datauserapi.application.command.shared.repository.FirmCommandRepository;
import uk.gov.justice.laa.datauserapi.application.command.shared.repository.OfficeCommandRepository;
import uk.gov.justice.laa.datauserapi.application.command.shared.repository.UserProfileCommandRepository;
import uk.gov.justice.laa.datauserapi.application.command.userprofile.CreateUserProfileCommand;
import uk.gov.justice.laa.datauserapi.contracts.domain.FirmType;
import uk.gov.justice.laa.datauserapi.contracts.domain.UserProfileSilasStatus;
import uk.gov.justice.laa.datauserapi.contracts.domain.UserProfileStatus;
import uk.gov.justice.laa.datauserapi.entity.App;
import uk.gov.justice.laa.datauserapi.entity.AppRole;
import uk.gov.justice.laa.datauserapi.entity.EntraUser;
import uk.gov.justice.laa.datauserapi.entity.Firm;
import uk.gov.justice.laa.datauserapi.entity.UserProfile;
import uk.gov.justice.laa.datauserapi.exception.UserProfileAssignmentException;
import uk.gov.justice.laa.datauserapi.exception.UserProfileCreationConflictException;
import uk.gov.justice.laa.datauserapi.model.InvitationStatus;

import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class CreateUserProfilePersistenceServiceTest {

    private static final UUID USER_ID = UUID.randomUUID();
    private static final UUID USER_ENTRA_OID = UUID.randomUUID();
    private static final UUID FIRM_ID = UUID.randomUUID();
    private static final UUID PROFILE_ID = UUID.randomUUID();
    private static final String ACTOR_OID = UUID.randomUUID().toString();

    @Mock
    private EntraUserCommandRepository userRepository;
    @Mock
    private UserProfileCommandRepository profileRepository;
    @Mock
    private FirmCommandRepository firmRepository;
    @Mock
    private AppRoleCommandRepository appRoleRepository;
    @Mock
    private OfficeCommandRepository officeRepository;
    @Mock
    private EntityManager entityManager;
    @Mock
    private ApplicationEventPublisher eventPublisher;

    private CreateUserProfilePersistenceService service;
    private EntraUser user;

    @BeforeEach
    void setUp() {
        service = new CreateUserProfilePersistenceService(userRepository, profileRepository, firmRepository,
                appRoleRepository, officeRepository, entityManager, eventPublisher,
                new SilasStatusRefreshBatchService(
                        mock(EntraUserCommandRepository.class), profileRepository, entityManager, 1));
        user = EntraUser.builder()
                .id(USER_ID)
                .entraOid(USER_ENTRA_OID.toString())
                .multiFirmUser(true)
                .invitationStatus(InvitationStatus.VERIFICATION_SUCCESS)
                .build();
        Firm firm = Firm.builder().id(FIRM_ID).type(FirmType.LEGAL_SERVICES_PROVIDER).enabled(true).build();
        lenient().when(userRepository.findByEntraOidForUpdate(USER_ENTRA_OID.toString()))
                .thenReturn(Optional.of(user));
        lenient().when(firmRepository.findEnabledByIdForUpdate(FIRM_ID)).thenReturn(Optional.of(firm));
        lenient().when(profileRepository.findProfilesWithRolesByUserId(USER_ID)).thenReturn(List.of());
        lenient().when(profileRepository.save(any(UserProfile.class))).thenAnswer(invocation -> {
            UserProfile profile = invocation.getArgument(0);
            profile.setId(PROFILE_ID);
            return profile;
        });
    }

    @Test
    void savesProfileActiveWhenUserHasNoProfilesWithoutRolesAndPublishesNoCcmsEvent() {
        when(officeRepository.findAllById(Set.of())).thenReturn(List.of());

        var result = service.createProfile(command(null), ACTOR_OID);

        assertThat(result.userProfileId()).isEqualTo(PROFILE_ID);
        verify(entityManager).refresh(user, LockModeType.PESSIMISTIC_WRITE);
        var saved = ArgumentCaptor.forClass(UserProfile.class);
        verify(profileRepository).save(saved.capture());
        assertThat(saved.getValue().isActiveProfile()).isTrue();
        assertThat(saved.getValue().getUserProfileStatus()).isEqualTo(UserProfileStatus.COMPLETE);
        assertThat(saved.getValue().getSilasStatus()).isEqualTo(UserProfileSilasStatus.NO_ACCESS_ASSIGNED);
        assertThat(saved.getValue().isLastCcmsSyncSuccessful()).isTrue();
        verifyNoInteractions(eventPublisher);
    }

    @Test
    void savesInactiveProfileWhenUserHasProfileInAnotherFirm() {
        UserProfile existing = UserProfile.builder()
                .firm(Firm.builder().id(UUID.randomUUID()).build()).build();
        when(profileRepository.findProfilesWithRolesByUserId(USER_ID)).thenReturn(List.of(existing));
        when(officeRepository.findAllById(Set.of())).thenReturn(List.of());

        service.createProfile(command(null), ACTOR_OID);

        var saved = ArgumentCaptor.forClass(UserProfile.class);
        verify(profileRepository).save(saved.capture());
        assertThat(saved.getValue().isActiveProfile()).isFalse();
    }

    @Test
    void publishesCcmsEventWhenAnAssignedRoleRequiresLegacySync() {
        App app = App.builder().id(UUID.randomUUID()).enabled(true).securityGroupOid("group").build();
        AppRole role = AppRole.builder().id(UUID.randomUUID()).name("role").description("role")
                .roleIdentifier("role").app(app).legacySync(true).build();
        when(appRoleRepository.findAllWithAppsByIdIn(Set.of(role.getId()))).thenReturn(List.of(role));
        when(officeRepository.findAllById(Set.of())).thenReturn(List.of());

        service.createProfile(command(List.of(role.getId())), ACTOR_OID);

        var saved = ArgumentCaptor.forClass(UserProfile.class);
        verify(profileRepository).save(saved.capture());
        assertThat(saved.getValue().getAppRoles()).containsExactly(role);
        assertThat(saved.getValue().isLastCcmsSyncSuccessful()).isFalse();
        verify(eventPublisher).publishEvent(new CreatedProfileCcmsSyncEvent(PROFILE_ID, ACTOR_OID));
    }

    @Test
    void rejectsRoleWhoseAppWasDisabledAfterInitialValidation() {
        App app = App.builder().id(UUID.randomUUID()).enabled(false).securityGroupOid("group").build();
        AppRole role = AppRole.builder().id(UUID.randomUUID()).name("role").description("role")
                .roleIdentifier("role").app(app).build();
        when(appRoleRepository.findAllWithAppsByIdIn(Set.of(role.getId()))).thenReturn(List.of(role));

        assertThatThrownBy(() -> service.createProfile(command(List.of(role.getId())), ACTOR_OID))
                .isInstanceOfSatisfying(UserProfileAssignmentException.class,
                        ex -> assertThat(ex.reason()).isEqualTo(UserProfileAssignmentException.Reason.INVALID_ROLE));

        verify(profileRepository, never()).save(any());
    }

    @Test
    void rechecksDuplicateProfileUnderTheLock() {
        UserProfile existing = UserProfile.builder()
                .firm(Firm.builder().id(FIRM_ID).build()).build();
        when(profileRepository.findProfilesWithRolesByUserId(USER_ID)).thenReturn(List.of(existing));

        assertThatThrownBy(() -> service.createProfile(command(null), ACTOR_OID))
                .isInstanceOfSatisfying(UserProfileCreationConflictException.class,
                        ex -> assertThat(ex.reason())
                                .isEqualTo(UserProfileCreationConflictException.Reason.DUPLICATE_PROFILE));

        verify(profileRepository, never()).save(any());
        verifyNoInteractions(eventPublisher);
    }

    @Test
    void rechecksMultiFirmStatusUnderTheLock() {
        user.setMultiFirmUser(false);

        assertThatThrownBy(() -> service.createProfile(command(null), ACTOR_OID))
                .isInstanceOfSatisfying(UserProfileCreationConflictException.class,
                        ex -> assertThat(ex.reason())
                                .isEqualTo(UserProfileCreationConflictException.Reason.USER_NOT_MULTI_FIRM));

        verify(profileRepository, never()).save(any());
    }

    private static CreateUserProfileCommand command(List<UUID> roleIds) {
        return new CreateUserProfileCommand(USER_ENTRA_OID, FIRM_ID, false, roleIds, null);
    }
}
