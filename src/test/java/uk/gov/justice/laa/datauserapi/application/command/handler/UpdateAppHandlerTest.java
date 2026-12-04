package uk.gov.justice.laa.datauserapi.application.command.handler;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import uk.gov.justice.laa.datauserapi.application.command.app.UpdateAppCommand;
import uk.gov.justice.laa.datauserapi.application.command.service.AppMetadataService;
import uk.gov.justice.laa.datauserapi.contracts.response.CommandResult;
import uk.gov.justice.laa.datauserapi.dto.AuthenticatedEntraUser;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class UpdateAppHandlerTest {

    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void delegatesCommandAndActorAndPreservesResult(boolean success) {
        AppMetadataService service = mock(AppMetadataService.class);
        UpdateAppCommand command = UpdateAppCommand.builder().appId(UUID.randomUUID()).build();
        AuthenticatedEntraUser actor = AuthenticatedEntraUser.builder().build();
        CommandResult expected = success ? CommandResult.success("updated") : CommandResult.failure("rejected");
        when(service.updateApp(command, actor)).thenReturn(expected);

        assertThat(new UpdateAppHandler(service).handle(command, actor)).isSameAs(expected);
        verify(service).updateApp(command, actor);
    }
}
