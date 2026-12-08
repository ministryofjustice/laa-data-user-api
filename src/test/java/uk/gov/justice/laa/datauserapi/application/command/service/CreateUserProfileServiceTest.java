package uk.gov.justice.laa.datauserapi.application.command.service;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InOrder;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import uk.gov.justice.laa.datauserapi.application.command.shared.repository.AppRoleCommandRepository;
import uk.gov.justice.laa.datauserapi.application.command.shared.repository.EntraUserCommandRepository;
import uk.gov.justice.laa.datauserapi.application.command.shared.repository.FirmCommandRepository;
import uk.gov.justice.laa.datauserapi.application.command.shared.repository.OfficeCommandRepository;
import uk.gov.justice.laa.datauserapi.application.command.shared.repository.UserProfileCommandRepository;
import uk.gov.justice.laa.datauserapi.application.command.userprofile.CreateUserProfileCommand;
import uk.gov.justice.laa.datauserapi.client.ts.TechServicesClient;
import uk.gov.justice.laa.datauserapi.contracts.response.CreateUserProfileResult;
import uk.gov.justice.laa.datauserapi.contracts.domain.FirmType;
import uk.gov.justice.laa.datauserapi.contracts.domain.UserType;
import uk.gov.justice.laa.datauserapi.dto.AuthenticatedAppRole;
import uk.gov.justice.laa.datauserapi.dto.AuthenticatedEntraUser;
import uk.gov.justice.laa.datauserapi.dto.AuthenticatedUserProfile;
import uk.gov.justice.laa.datauserapi.entity.App;
import uk.gov.justice.laa.datauserapi.entity.AppRole;
import uk.gov.justice.laa.datauserapi.entity.EntraUser;
import uk.gov.justice.laa.datauserapi.entity.Firm;
import uk.gov.justice.laa.datauserapi.entity.UserProfile;
import uk.gov.justice.laa.datauserapi.exception.TechServicesRoleAssignmentException;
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
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class CreateUserProfileServiceTest {

    private static final UUID USER_ID = UUID.randomUUID();
    private static final UUID USER_ENTRA_OID = UUID.randomUUID();
    private static final UUID FIRM_ID = UUID.randomUUID();
    private static final UUID PROFILE_ID = UUID.randomUUID();
    private static final UUID ACTOR_ROLE_ID = UUID.randomUUID();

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
    private TechServicesClient techServicesClient;
    @Mock
    private CreateUserProfilePersistenceService persistenceService;

    private CreateUserProfileService service;
    private EntraUser user;
    private Firm firm;

    @BeforeEach
    void setUp() {
        service = new CreateUserProfileService(userRepository, profileRepository, firmRepository, appRoleRepository,
                officeRepository, techServicesClient, persistenceService);
        user = EntraUser.builder()
                .id(USER_ID)
                .entraOid(USER_ENTRA_OID.toString())
                .multiFirmUser(true)
                .invitationStatus(InvitationStatus.VERIFICATION_SUCCESS)
                .build();
        firm = Firm.builder().id(FIRM_ID).type(FirmType.LEGAL_SERVICES_PROVIDER).enabled(true).build();
        lenient().when(userRepository.findByEntraOid(USER_ENTRA_OID.toString())).thenReturn(Optional.of(user));
        lenient().when(firmRepository.findById(FIRM_ID)).thenReturn(Optional.of(firm));
        lenient().when(profileRepository.findProfilesWithRolesByUserId(USER_ID)).thenReturn(List.of());
        lenient().when(persistenceService.save(any(), any()))
                .thenReturn(CreateUserProfileResult.created(PROFILE_ID));
    }

    @Test
    void savesWithoutTechServicesWhenNoRoleIdsAreIncluded() {
        when(officeRepository.findAllById(Set.of())).thenReturn(List.of());

        var result = service.create(command(null, null, null), actor(Set.of()));

        assertThat(result.userProfileId()).isEqualTo(PROFILE_ID);
        verify(persistenceService).save(command(null, null, null), ACTOR_OID.toString());
        verifyNoInteractions(techServicesClient);
    }

    @Test
    void synchronisesCombinedGroupsBeforeSavingLocally() {
        AppRole existingRole = role(UUID.randomUUID(), "existing-group", false, null, null);
        UserProfile existingProfile = UserProfile.builder()
                .id(UUID.randomUUID())
                .firm(Firm.builder().id(UUID.randomUUID()).build())
                .appRoles(Set.of(existingRole))
                .activeProfile(true)
                .build();
        when(profileRepository.findProfilesWithRolesByUserId(USER_ID)).thenReturn(List.of(existingProfile));
        AppRole selectedRole = role(UUID.randomUUID(), "new-group", true, null, null);
        when(appRoleRepository.findAllWithAppsByIdIn(Set.of(selectedRole.getId()))).thenReturn(List.of(selectedRole));
        when(appRoleRepository.findAssignmentRestrictionsByAssignableRoleIds(Set.of(selectedRole.getId())))
                .thenReturn(List.of());
        when(officeRepository.findAllById(Set.of())).thenReturn(List.of());
        InOrder order = inOrder(techServicesClient, persistenceService);
        CreateUserProfileCommand command = command(List.of(selectedRole.getId()), false, null);

        var result = service.create(command, actor(Set.of()));

        assertThat(result.userProfileId()).isEqualTo(PROFILE_ID);
        order.verify(techServicesClient).updateRoleAssignment(
                USER_ENTRA_OID.toString(), Set.of("existing-group", "new-group"));
        order.verify(persistenceService).save(command, ACTOR_OID.toString());
    }

    @Test
    void propagatesLocalSaveFailureAfterTechServicesSucceeds() {
        AppRole selectedRole = role(UUID.randomUUID(), "new-group", false, null, null);
        when(appRoleRepository.findAllWithAppsByIdIn(Set.of(selectedRole.getId()))).thenReturn(List.of(selectedRole));
        when(appRoleRepository.findAssignmentRestrictionsByAssignableRoleIds(Set.of(selectedRole.getId())))
                .thenReturn(List.of());
        when(officeRepository.findAllById(Set.of())).thenReturn(List.of());
        UserProfileCreationConflictException failure = new UserProfileCreationConflictException(
                UserProfileCreationConflictException.Reason.DUPLICATE_PROFILE);
        when(persistenceService.save(any(), any())).thenThrow(failure);

        assertThatThrownBy(() -> service.create(command(List.of(selectedRole.getId()), null, null), actor(Set.of())))
                .isSameAs(failure);

        verify(techServicesClient).updateRoleAssignment(USER_ENTRA_OID.toString(), Set.of("new-group"));
    }

    @Test
    void doesNotPersistProfileWhenTechServicesRoleUpdateFails() {
        AppRole selectedRole = role(UUID.randomUUID(), "new-group", false, null, null);
        when(appRoleRepository.findAllWithAppsByIdIn(Set.of(selectedRole.getId()))).thenReturn(List.of(selectedRole));
        when(appRoleRepository.findAssignmentRestrictionsByAssignableRoleIds(Set.of(selectedRole.getId())))
                .thenReturn(List.of());
        when(officeRepository.findAllById(Set.of())).thenReturn(List.of());
        TechServicesRoleAssignmentException failure = new TechServicesRoleAssignmentException(
                org.springframework.http.HttpStatus.SERVICE_UNAVAILABLE,
                TechServicesRoleAssignmentException.Reason.DOWNSTREAM_UNAVAILABLE, null);
        org.mockito.Mockito.doThrow(failure).when(techServicesClient)
                .updateRoleAssignment(USER_ENTRA_OID.toString(), Set.of("new-group"));

        assertThatThrownBy(() -> service.create(command(List.of(selectedRole.getId()), null, null), actor(Set.of())))
                .isSameAs(failure);

        verifyNoInteractions(persistenceService);
    }

    @Test
    void rejectsDuplicateProfileForFirm() {
        UserProfile existingProfile = UserProfile.builder().firm(firm).build();
        when(profileRepository.findProfilesWithRolesByUserId(USER_ID)).thenReturn(List.of(existingProfile));

        assertThatThrownBy(() -> service.create(command(null, false, null), actor(Set.of())))
                .isInstanceOfSatisfying(UserProfileCreationConflictException.class,
                        ex -> assertThat(ex.reason()).isEqualTo(
                                UserProfileCreationConflictException.Reason.DUPLICATE_PROFILE));

        verifyNoInteractions(techServicesClient, appRoleRepository, officeRepository);
        verifyNoInteractions(persistenceService);
    }

    @Test
    void rejectsRoleThatDoesNotAllowExternalUserType() {
        AppRole selectedRole = role(UUID.randomUUID(), "new-group", false,
                new UserType[]{UserType.INTERNAL}, null);
        when(appRoleRepository.findAllWithAppsByIdIn(Set.of(selectedRole.getId()))).thenReturn(List.of(selectedRole));

        assertThatThrownBy(() -> service.create(command(List.of(selectedRole.getId()), null, null), actor(Set.of())))
                .isInstanceOfSatisfying(UserProfileAssignmentException.class,
                        ex -> assertThat(ex.reason()).isEqualTo(
                                UserProfileAssignmentException.Reason.ROLE_USER_TYPE_RESTRICTION));

        verifyNoInteractions(techServicesClient);
        verifyNoInteractions(persistenceService);
    }

    @Test
    void rejectsRoleRestrictedToAnotherFirmType() {
        AppRole selectedRole = role(UUID.randomUUID(), "new-group", false,
                null, new FirmType[]{FirmType.ADVOCATE});
        when(appRoleRepository.findAllWithAppsByIdIn(Set.of(selectedRole.getId()))).thenReturn(List.of(selectedRole));

        assertThatThrownBy(() -> service.create(command(List.of(selectedRole.getId()), null, null), actor(Set.of())))
                .isInstanceOfSatisfying(UserProfileAssignmentException.class,
                        ex -> assertThat(ex.reason()).isEqualTo(
                                UserProfileAssignmentException.Reason.ROLE_FIRM_TYPE_RESTRICTION));

        verifyNoInteractions(techServicesClient);
    }

    @Test
    void rejectsRoleWhenActorLacksRequiredAssigningRole() {
        AppRole selectedRole = role(UUID.randomUUID(), "new-group", false, null, null);
        AppRole assigningRole = role(ACTOR_ROLE_ID, "actor-group", false, null, null);
        var restriction = uk.gov.justice.laa.datauserapi.entity.RoleAssignment.builder()
                .assignableRole(selectedRole)
                .assigningRole(assigningRole)
                .build();
        when(appRoleRepository.findAllWithAppsByIdIn(Set.of(selectedRole.getId()))).thenReturn(List.of(selectedRole));
        when(appRoleRepository.findAssignmentRestrictionsByAssignableRoleIds(Set.of(selectedRole.getId())))
                .thenReturn(List.of(restriction));

        assertThatThrownBy(() -> service.create(
                command(List.of(selectedRole.getId()), null, null), actor(Set.of(UUID.randomUUID()))))
                .isInstanceOfSatisfying(UserProfileAssignmentException.class,
                        ex -> assertThat(ex.reason()).isEqualTo(
                                UserProfileAssignmentException.Reason.ROLE_ASSIGNMENT_RESTRICTION));

        verifyNoInteractions(techServicesClient);
    }

    @Test
    void rejectsRoleWhoseOnlyAssigningRoleIsInDisabledApp() {
        AppRole selectedRole = role(UUID.randomUUID(), "new-group", false, null, null);
        AppRole assigningRole = role(ACTOR_ROLE_ID, "actor-group", false, null, null);
        assigningRole.getApp().setEnabled(false);
        var restriction = uk.gov.justice.laa.datauserapi.entity.RoleAssignment.builder()
                .assignableRole(selectedRole)
                .assigningRole(assigningRole)
                .build();
        when(appRoleRepository.findAllWithAppsByIdIn(Set.of(selectedRole.getId()))).thenReturn(List.of(selectedRole));
        when(appRoleRepository.findAssignmentRestrictionsByAssignableRoleIds(Set.of(selectedRole.getId())))
                .thenReturn(List.of(restriction));

        assertThatThrownBy(() -> service.create(
                command(List.of(selectedRole.getId()), null, null), actor(Set.of(ACTOR_ROLE_ID))))
                .isInstanceOfSatisfying(UserProfileAssignmentException.class,
                        ex -> assertThat(ex.reason()).isEqualTo(
                                UserProfileAssignmentException.Reason.ROLE_ASSIGNMENT_RESTRICTION));

        verifyNoInteractions(techServicesClient);
    }

    @Test
    void rejectsOfficesWhenUnrestrictedAccessIsRequested() {
        UUID officeId = UUID.randomUUID();

        assertThatThrownBy(() -> service.create(
                command(null, true, List.of(officeId)), actor(Set.of())))
                .isInstanceOfSatisfying(UserProfileAssignmentException.class,
                        ex -> assertThat(ex.reason()).isEqualTo(
                                UserProfileAssignmentException.Reason.CONFLICTING_OFFICE_ACCESS));

        verifyNoInteractions(techServicesClient);
        verifyNoInteractions(persistenceService);
    }

    @Test
    void rejectsNonMultiFirmUser() {
        user.setMultiFirmUser(false);

        assertThatThrownBy(() -> service.create(command(null, false, null), actor(Set.of())))
                .isInstanceOfSatisfying(UserProfileCreationConflictException.class,
                        ex -> assertThat(ex.reason()).isEqualTo(
                                UserProfileCreationConflictException.Reason.USER_NOT_MULTI_FIRM));

        verifyNoInteractions(firmRepository, profileRepository, techServicesClient, persistenceService);
    }

    private static CreateUserProfileCommand command(
            List<UUID> roleIds, Boolean unrestricted, List<UUID> officeIds) {
        return new CreateUserProfileCommand(USER_ENTRA_OID, FIRM_ID, unrestricted, roleIds, officeIds);
    }

    private static AuthenticatedEntraUser actor(Set<UUID> roleIds) {
        Set<AuthenticatedAppRole> appRoles = roleIds.stream()
                .map(id -> new AuthenticatedAppRole(id, "actor-role", 0, "identifier",
                        false, null, null, "description", false, null, Set.of()))
                .collect(java.util.stream.Collectors.toSet());
        AuthenticatedUserProfile profile = AuthenticatedUserProfile.builder()
                .activeProfile(true)
                .userType(UserType.INTERNAL)
                .appRoles(appRoles)
                .build();
        return AuthenticatedEntraUser.builder().entraOid(ACTOR_OID.toString()).activeProfile(profile).build();
    }

    private static AppRole role(UUID id, String groupId, boolean legacySync,
                                UserType[] userTypeRestriction, FirmType[] firmTypeRestriction) {
        App app = App.builder().id(UUID.randomUUID()).enabled(true).securityGroupOid(groupId).build();
        return AppRole.builder().id(id).name("role").description("role").roleIdentifier("role")
                .app(app).legacySync(legacySync).userTypeRestriction(userTypeRestriction)
                .firmTypeRestriction(firmTypeRestriction).build();
    }

    private static final UUID ACTOR_OID = UUID.randomUUID();
}
