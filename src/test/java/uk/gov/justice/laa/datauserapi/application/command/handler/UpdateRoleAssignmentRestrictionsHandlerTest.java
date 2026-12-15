package uk.gov.justice.laa.datauserapi.application.command.handler;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.util.Set;
import java.util.UUID;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import uk.gov.justice.laa.datauserapi.application.command.approle.UpdateRoleAssignmentRestrictionsCommand;
import uk.gov.justice.laa.datauserapi.application.command.service.RoleAssignmentRestrictionCommandService;
import uk.gov.justice.laa.datauserapi.contracts.response.CommandResult;
import uk.gov.justice.laa.datauserapi.dto.AuthenticatedEntraUser;

class UpdateRoleAssignmentRestrictionsHandlerTest {

    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void delegatesCommandAndActorAndPreservesResult(boolean success) {
        RoleAssignmentRestrictionCommandService service = mock(RoleAssignmentRestrictionCommandService.class);
        UpdateRoleAssignmentRestrictionsCommand command = UpdateRoleAssignmentRestrictionsCommand.builder()
                .assignableRoleId(UUID.randomUUID())
                .assigningRoleIds(Set.of())
                .build();
        AuthenticatedEntraUser actor = AuthenticatedEntraUser.builder().build();
        CommandResult expected = success ? CommandResult.success("updated") : CommandResult.failure("rejected");
        when(service.updateRestrictions(command, actor)).thenReturn(expected);

        assertThat(new UpdateRoleAssignmentRestrictionsHandler(service).handle(command, actor)).isSameAs(expected);
        verify(service).updateRestrictions(command, actor);
    }
}
