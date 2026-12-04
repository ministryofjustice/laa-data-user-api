package uk.gov.justice.laa.datauserapi.application.command.handler;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import uk.gov.justice.laa.datauserapi.application.command.app.ReorderAppsCommand;
import uk.gov.justice.laa.datauserapi.application.command.service.AppMetadataService;
import uk.gov.justice.laa.datauserapi.contracts.response.CommandResult;
import uk.gov.justice.laa.datauserapi.dto.AuthenticatedEntraUser;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class ReorderAppsHandlerTest {

    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void delegatesCommandAndActorAndPreservesResult(boolean success) {
        AppMetadataService service = mock(AppMetadataService.class);
        ReorderAppsCommand command = ReorderAppsCommand.builder().appOrdinals(List.of()).build();
        AuthenticatedEntraUser actor = AuthenticatedEntraUser.builder().build();
        CommandResult expected = success ? CommandResult.success("reordered") : CommandResult.failure("rejected");
        when(service.reorderApps(command, actor)).thenReturn(expected);

        assertThat(new ReorderAppsHandler(service).handle(command, actor)).isSameAs(expected);
        verify(service).reorderApps(command, actor);
    }
}
