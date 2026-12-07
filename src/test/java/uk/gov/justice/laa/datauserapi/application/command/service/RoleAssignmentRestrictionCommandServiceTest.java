package uk.gov.justice.laa.datauserapi.application.command.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyCollection;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import uk.gov.justice.laa.datauserapi.application.command.approle.RoleAssignmentEdge;
import uk.gov.justice.laa.datauserapi.application.command.approle.UpdateRoleAssignmentRestrictionsCommand;
import uk.gov.justice.laa.datauserapi.application.command.shared.repository.AppRoleCommandRepository;
import uk.gov.justice.laa.datauserapi.application.command.shared.repository.RoleAssignmentCommandRepository;
import uk.gov.justice.laa.datauserapi.contracts.domain.UserType;
import uk.gov.justice.laa.datauserapi.contracts.response.CommandResult;
import uk.gov.justice.laa.datauserapi.dto.AuthenticatedEntraUser;
import uk.gov.justice.laa.datauserapi.entity.App;
import uk.gov.justice.laa.datauserapi.entity.AppRole;
import uk.gov.justice.laa.datauserapi.entity.RoleAssignment;
import uk.gov.justice.laa.datauserapi.exception.AppRoleNotFoundException;
import uk.gov.justice.laa.datauserapi.exception.InvalidRequestException;

@ExtendWith(MockitoExtension.class)
class RoleAssignmentRestrictionCommandServiceTest {

    @Mock
    private AppRoleCommandRepository appRoleCommandRepository;

    @Mock
    private RoleAssignmentCommandRepository roleAssignmentCommandRepository;

    private RoleAssignmentRestrictionCommandService service;

    private final AuthenticatedEntraUser actor =
            AuthenticatedEntraUser.builder().id(UUID.randomUUID()).entraOid("actorOid").build();

    @BeforeEach
    void setUp() {
        service = new RoleAssignmentRestrictionCommandService(appRoleCommandRepository, roleAssignmentCommandRepository);
    }

    @Test
    void replacesRestrictionsWithTheDesiredSet() {
        AppRole target = role(UUID.randomUUID(), null);
        AppRole assigner = role(UUID.randomUUID(), null);
        when(appRoleCommandRepository.findEligibleById(target.getId())).thenReturn(Optional.of(target));
        when(appRoleCommandRepository.findAllEligibleById(Set.of(assigner.getId()))).thenReturn(List.of(assigner));
        when(roleAssignmentCommandRepository.findByAssignableRole_Id(target.getId())).thenReturn(List.of());
        when(roleAssignmentCommandRepository.findAllEdges()).thenReturn(List.of());

        CommandResult result = service.updateRestrictions(command(target.getId(), Set.of(assigner.getId())), actor);

        assertThat(result.success()).isTrue();
        verify(roleAssignmentCommandRepository).deleteByAssignableRole_Id(target.getId());
        @SuppressWarnings("unchecked")
        ArgumentCaptor<List<RoleAssignment>> saved = ArgumentCaptor.forClass(List.class);
        verify(roleAssignmentCommandRepository).saveAll(saved.capture());
        assertThat(saved.getValue()).hasSize(1);
        RoleAssignment savedAssignment = saved.getValue().get(0);
        assertThat(savedAssignment.getAssigningRole()).isSameAs(assigner);
        assertThat(savedAssignment.getAssignableRole()).isSameAs(target);
    }

    @Test
    void emptyAssigningRoleIdsClearsAllRestrictions() {
        AppRole target = role(UUID.randomUUID(), null);
        AppRole existingAssigner = role(UUID.randomUUID(), null);
        when(appRoleCommandRepository.findEligibleById(target.getId())).thenReturn(Optional.of(target));
        when(roleAssignmentCommandRepository.findByAssignableRole_Id(target.getId())).thenReturn(
                List.of(RoleAssignment.builder().assigningRole(existingAssigner).assignableRole(target).build()));

        CommandResult result = service.updateRestrictions(command(target.getId(), Set.of()), actor);

        assertThat(result.success()).isTrue();
        verify(roleAssignmentCommandRepository).deleteByAssignableRole_Id(target.getId());
        verify(roleAssignmentCommandRepository, never()).saveAll(anyCollection());
    }

    @Test
    void identicalResubmissionIsNoOpAndDoesNotWriteOrReportChange() {
        UUID assignerId = UUID.randomUUID();
        AppRole target = role(UUID.randomUUID(), null);
        AppRole assigner = role(assignerId, null);
        when(appRoleCommandRepository.findEligibleById(target.getId())).thenReturn(Optional.of(target));
        when(appRoleCommandRepository.findAllEligibleById(Set.of(assignerId))).thenReturn(List.of(assigner));
        when(roleAssignmentCommandRepository.findByAssignableRole_Id(target.getId())).thenReturn(
                List.of(RoleAssignment.builder().assigningRole(assigner).assignableRole(target).build()));
        when(roleAssignmentCommandRepository.findAllEdges()).thenReturn(List.of());

        CommandResult result = service.updateRestrictions(command(target.getId(), Set.of(assignerId)), actor);

        assertThat(result.success()).isTrue();
        verify(roleAssignmentCommandRepository, never()).deleteByAssignableRole_Id(any());
        verify(roleAssignmentCommandRepository, never()).saveAll(anyCollection());
    }

    @Test
    void throwsNotFoundWhenAssignableRoleIsMissingOrIneligible() {
        UUID targetId = UUID.randomUUID();
        when(appRoleCommandRepository.findEligibleById(targetId)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.updateRestrictions(command(targetId, Set.of()), actor))
                .isInstanceOf(AppRoleNotFoundException.class);

        verify(roleAssignmentCommandRepository, never()).deleteByAssignableRole_Id(any());
    }

    @Test
    void throwsNotFoundWhenAnAssigningRoleIsMissingOrIneligible() {
        AppRole target = role(UUID.randomUUID(), null);
        UUID missingAssignerId = UUID.randomUUID();
        when(appRoleCommandRepository.findEligibleById(target.getId())).thenReturn(Optional.of(target));
        when(appRoleCommandRepository.findAllEligibleById(Set.of(missingAssignerId))).thenReturn(List.of());

        assertThatThrownBy(() -> service.updateRestrictions(command(target.getId(), Set.of(missingAssignerId)), actor))
                .isInstanceOf(AppRoleNotFoundException.class);

        verify(roleAssignmentCommandRepository, never()).deleteByAssignableRole_Id(any());
        verify(roleAssignmentCommandRepository, never()).saveAll(anyCollection());
    }

    @Test
    void rejectsSelfAssignmentWithoutTouchingPersistence() {
        AppRole target = role(UUID.randomUUID(), null);
        when(appRoleCommandRepository.findEligibleById(target.getId())).thenReturn(Optional.of(target));

        assertThatThrownBy(() -> service.updateRestrictions(command(target.getId(), Set.of(target.getId())), actor))
                .isInstanceOf(InvalidRequestException.class)
                .extracting(ex -> ((InvalidRequestException) ex).reason())
                .isEqualTo(InvalidRequestException.Reason.SELF_ASSIGNING_ROLE);

        verify(roleAssignmentCommandRepository, never()).deleteByAssignableRole_Id(any());
    }

    @Test
    void rejectsRestrictionsThatWouldCreateTransitiveCycle() {
        AppRole roleA = role(UUID.randomUUID(), null);
        AppRole roleB = role(UUID.randomUUID(), null);
        AppRole roleC = role(UUID.randomUUID(), null);
        // Existing graph: A assigns B, B assigns C. Adding "C assigns A" would close the loop A -> B -> C -> A.
        when(appRoleCommandRepository.findEligibleById(roleA.getId())).thenReturn(Optional.of(roleA));
        when(appRoleCommandRepository.findAllEligibleById(Set.of(roleC.getId()))).thenReturn(List.of(roleC));
        when(roleAssignmentCommandRepository.findAllEdges()).thenReturn(List.of(
                new RoleAssignmentEdge(roleA.getId(), roleB.getId()),
                new RoleAssignmentEdge(roleB.getId(), roleC.getId())));

        assertThatThrownBy(() -> service.updateRestrictions(command(roleA.getId(), Set.of(roleC.getId())), actor))
                .isInstanceOf(InvalidRequestException.class)
                .extracting(ex -> ((InvalidRequestException) ex).reason())
                .isEqualTo(InvalidRequestException.Reason.ROLE_ASSIGNMENT_CYCLE);

        verify(roleAssignmentCommandRepository, never()).deleteByAssignableRole_Id(any());
    }

    @Test
    void rejectsAssigningRoleWithDisjointUserTypeRestriction() {
        AppRole target = role(UUID.randomUUID(), new UserType[] {UserType.INTERNAL});
        AppRole assigner = role(UUID.randomUUID(), new UserType[] {UserType.EXTERNAL});
        when(appRoleCommandRepository.findEligibleById(target.getId())).thenReturn(Optional.of(target));
        when(appRoleCommandRepository.findAllEligibleById(Set.of(assigner.getId()))).thenReturn(List.of(assigner));

        assertThatThrownBy(() -> service.updateRestrictions(command(target.getId(), Set.of(assigner.getId())), actor))
                .isInstanceOf(InvalidRequestException.class)
                .extracting(ex -> ((InvalidRequestException) ex).reason())
                .isEqualTo(InvalidRequestException.Reason.CONFLICTING_USER_TYPE_RESTRICTION);

        verify(roleAssignmentCommandRepository, never()).deleteByAssignableRole_Id(any());
    }

    @Test
    void allowsAssigningRoleWithOverlappingUserTypeRestriction() {
        AppRole target = role(UUID.randomUUID(), new UserType[] {UserType.INTERNAL});
        AppRole assigner = role(UUID.randomUUID(), new UserType[] {UserType.INTERNAL, UserType.EXTERNAL});
        when(appRoleCommandRepository.findEligibleById(target.getId())).thenReturn(Optional.of(target));
        when(appRoleCommandRepository.findAllEligibleById(Set.of(assigner.getId()))).thenReturn(List.of(assigner));
        when(roleAssignmentCommandRepository.findByAssignableRole_Id(target.getId())).thenReturn(List.of());
        when(roleAssignmentCommandRepository.findAllEdges()).thenReturn(List.of());

        CommandResult result = service.updateRestrictions(command(target.getId(), Set.of(assigner.getId())), actor);

        assertThat(result.success()).isTrue();
    }

    private static UpdateRoleAssignmentRestrictionsCommand command(UUID targetId, Set<UUID> assigningRoleIds) {
        return UpdateRoleAssignmentRestrictionsCommand.builder()
                .assignableRoleId(targetId)
                .assigningRoleIds(assigningRoleIds)
                .build();
    }

    private static AppRole role(UUID id, UserType[] userTypeRestriction) {
        return AppRole.builder()
                .id(id)
                .app(App.builder().id(UUID.randomUUID()).build())
                .name("role-" + id)
                .description("description")
                .userTypeRestriction(userTypeRestriction)
                .build();
    }
}
