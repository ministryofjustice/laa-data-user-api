package uk.gov.justice.laa.datauserapi.application.command.service;

import org.junit.jupiter.api.Test;
import uk.gov.justice.laa.datauserapi.application.command.userprofile.DeleteUserProfileCommand;
import uk.gov.justice.laa.datauserapi.dto.AuthenticatedEntraUser;
import uk.gov.justice.laa.datauserapi.exception.DeleteUserProfileUnavailableException;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThatThrownBy;

class DeleteUserProfileServiceTest {

    @Test
    void failsClosedUntilCrossRequestCoordinationIsAvailable() {
        DeleteUserProfileCommand command = new DeleteUserProfileCommand(UUID.randomUUID(), UUID.randomUUID());
        AuthenticatedEntraUser actor = AuthenticatedEntraUser.builder().id(UUID.randomUUID()).build();

        assertThatThrownBy(() -> new DeleteUserProfileService().delete(command, actor))
                .isInstanceOf(DeleteUserProfileUnavailableException.class);
    }
}
