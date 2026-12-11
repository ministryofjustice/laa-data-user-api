package uk.gov.justice.laa.datauserapi.application.command.controller;

import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import uk.gov.justice.laa.datauserapi.application.command.handler.DeleteUserProfileHandler;
import uk.gov.justice.laa.datauserapi.application.command.mapper.DeleteUserProfileMapper;
import uk.gov.justice.laa.datauserapi.application.command.userprofile.DeleteUserProfileCommand;
import uk.gov.justice.laa.datauserapi.contracts.request.DeleteUserProfileRequest;
import uk.gov.justice.laa.datauserapi.contracts.response.CommandResult;
import uk.gov.justice.laa.datauserapi.dto.AuthenticatedEntraUser;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class DeleteUserProfileCommandControllerTest {

    @Test
    void mapsTheRequestAndPassesTheActorToTheHandler() {
        DeleteUserProfileHandler handler = mock(DeleteUserProfileHandler.class);
        DeleteUserProfileCommandController controller =
                new DeleteUserProfileCommandController(handler, new DeleteUserProfileMapper());
        UUID userId = UUID.randomUUID();
        UUID profileId = UUID.randomUUID();
        DeleteUserProfileRequest request = new DeleteUserProfileRequest(userId, profileId);
        DeleteUserProfileCommand command = new DeleteUserProfileCommand(userId, profileId);
        AuthenticatedEntraUser actor = AuthenticatedEntraUser.builder().id(UUID.randomUUID()).build();
        CommandResult expected = CommandResult.success("deleted");
        when(handler.handle(command, actor)).thenReturn(expected);

        var response = controller.deleteProfile(request, actor);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(response.getBody()).isSameAs(expected);
        verify(handler).handle(command, actor);
    }
}
