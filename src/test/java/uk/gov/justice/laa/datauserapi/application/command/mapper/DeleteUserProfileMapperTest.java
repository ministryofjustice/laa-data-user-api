package uk.gov.justice.laa.datauserapi.application.command.mapper;

import org.junit.jupiter.api.Test;
import uk.gov.justice.laa.datauserapi.application.command.userprofile.DeleteUserProfileCommand;
import uk.gov.justice.laa.datauserapi.contracts.request.DeleteUserProfileRequest;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

class DeleteUserProfileMapperTest {

    @Test
    void mapsBothIdentifiers() {
        UUID userId = UUID.randomUUID();
        UUID profileId = UUID.randomUUID();

        assertThat(new DeleteUserProfileMapper().toCommand(new DeleteUserProfileRequest(userId, profileId)))
                .isEqualTo(new DeleteUserProfileCommand(userId, profileId));
    }
}
