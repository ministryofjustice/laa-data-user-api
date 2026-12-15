package uk.gov.justice.laa.datauserapi.application.command.controller;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import uk.gov.justice.laa.datauserapi.application.command.app.ReorderAppsCommand;
import uk.gov.justice.laa.datauserapi.application.command.app.UpdateAppCommand;
import uk.gov.justice.laa.datauserapi.application.command.handler.ReorderAppsHandler;
import uk.gov.justice.laa.datauserapi.application.command.handler.UpdateAppHandler;
import uk.gov.justice.laa.datauserapi.application.command.mapper.AppMetadataMapper;
import uk.gov.justice.laa.datauserapi.application.command.model.AppOrdinal;
import uk.gov.justice.laa.datauserapi.contracts.request.AppOrdinalRequest;
import uk.gov.justice.laa.datauserapi.contracts.request.ReorderAppsRequest;
import uk.gov.justice.laa.datauserapi.contracts.request.UpdateAppRequest;
import uk.gov.justice.laa.datauserapi.contracts.response.CommandResult;
import uk.gov.justice.laa.datauserapi.dto.AuthenticatedEntraUser;

import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class AppCommandControllerTest {

    @Mock
    private UpdateAppHandler updateAppHandler;

    @Mock
    private ReorderAppsHandler reorderAppsHandler;

    @Mock
    private AppMetadataMapper mapper;

    private AppCommandController controller;

    @BeforeEach
    void setUp() {
        controller = new AppCommandController(updateAppHandler, reorderAppsHandler, mapper);
    }

    @Test
    void updateApp_mapsRequestAndReturnsOk() {
        AuthenticatedEntraUser actor = AuthenticatedEntraUser.builder().entraOid("actor-oid").build();
        UpdateAppRequest request = new UpdateAppRequest(UUID.randomUUID(), "New description", true);
        UpdateAppCommand command = UpdateAppCommand.builder()
                .appId(request.appId()).description(request.description()).active(request.active()).build();
        CommandResult expected = CommandResult.success("Updated app " + request.appId());
        when(mapper.toUpdateAppCommand(request)).thenReturn(command);
        when(updateAppHandler.handle(command, actor)).thenReturn(expected);

        ResponseEntity<CommandResult> response = controller.updateApp(request, actor);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(response.getBody()).isSameAs(expected);
        verify(mapper).toUpdateAppCommand(request);
        verify(updateAppHandler).handle(command, actor);
    }

    @Test
    void reorderApps_mapsRequestAndReturnsOk() {
        AuthenticatedEntraUser actor = AuthenticatedEntraUser.builder().entraOid("actor-oid").build();
        UUID appId = UUID.randomUUID();
        ReorderAppsRequest request = new ReorderAppsRequest(List.of(new AppOrdinalRequest(appId, 0)));
        ReorderAppsCommand command = ReorderAppsCommand.builder()
                .appOrdinals(List.of(new AppOrdinal(appId, 0))).build();
        CommandResult expected = CommandResult.success("Reordered 1 apps");
        when(mapper.toReorderAppsCommand(request)).thenReturn(command);
        when(reorderAppsHandler.handle(command, actor)).thenReturn(expected);

        ResponseEntity<CommandResult> response = controller.reorderApps(request, actor);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(response.getBody()).isSameAs(expected);
        verify(mapper).toReorderAppsCommand(request);
        verify(reorderAppsHandler).handle(command, actor);
    }
}
