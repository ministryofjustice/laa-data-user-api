package uk.gov.justice.laa.datauserapi.application.command.controller;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.when;

import java.util.Set;
import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;

import uk.gov.justice.laa.datauserapi.application.command.approle.UpdateRoleAssignmentRestrictionsCommand;
import uk.gov.justice.laa.datauserapi.application.command.handler.UpdateRoleAssignmentRestrictionsHandler;
import uk.gov.justice.laa.datauserapi.application.command.mapper.UpdateRoleAssignmentRestrictionsMapper;
import uk.gov.justice.laa.datauserapi.contracts.request.UpdateRoleAssignmentRestrictionsRequest;
import uk.gov.justice.laa.datauserapi.contracts.response.CommandResult;
import uk.gov.justice.laa.datauserapi.dto.AuthenticatedEntraUser;

@ExtendWith(MockitoExtension.class)
class RoleAssignmentCommandControllerUnitTest {

    @Mock
    private UpdateRoleAssignmentRestrictionsHandler handler;

    @Mock
    private UpdateRoleAssignmentRestrictionsMapper mapper;

    @InjectMocks
    private RoleAssignmentCommandController controller;

    private final AuthenticatedEntraUser actor =
            AuthenticatedEntraUser.builder().entraOid("actor-oid").build();

    @Test
    void updateRestrictions_mapsRequestAndDelegatesToHandler() {
        UUID assignableRoleId = UUID.randomUUID();
        UUID assigningRoleId = UUID.randomUUID();
        UpdateRoleAssignmentRestrictionsRequest request =
                new UpdateRoleAssignmentRestrictionsRequest(assignableRoleId, Set.of(assigningRoleId));
        UpdateRoleAssignmentRestrictionsCommand command = UpdateRoleAssignmentRestrictionsCommand.builder()
                .assignableRoleId(assignableRoleId)
                .assigningRoleIds(Set.of(assigningRoleId))
                .build();
        CommandResult expected = CommandResult.success("restrictions updated");
        when(mapper.toCommand(request)).thenReturn(command);
        when(handler.handle(command, actor)).thenReturn(expected);

        ResponseEntity<CommandResult> response = controller.updateRestrictions(request, actor);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(response.getBody()).isSameAs(expected);
    }

    @Test
    void updateRestrictions_returnsHandlerFailureResult() {
        UUID assignableRoleId = UUID.randomUUID();
        UpdateRoleAssignmentRestrictionsRequest request =
                new UpdateRoleAssignmentRestrictionsRequest(assignableRoleId, Set.of());
        UpdateRoleAssignmentRestrictionsCommand command = UpdateRoleAssignmentRestrictionsCommand.builder()
                .assignableRoleId(assignableRoleId)
                .assigningRoleIds(Set.of())
                .build();
        CommandResult failure = CommandResult.failure("rejected");
        when(mapper.toCommand(request)).thenReturn(command);
        when(handler.handle(command, actor)).thenReturn(failure);

        ResponseEntity<CommandResult> response = controller.updateRestrictions(request, actor);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(response.getBody()).isSameAs(failure);
    }
}
