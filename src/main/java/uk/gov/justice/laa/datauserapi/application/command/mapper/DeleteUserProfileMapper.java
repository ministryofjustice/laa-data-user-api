package uk.gov.justice.laa.datauserapi.application.command.mapper;

import org.springframework.stereotype.Component;
import uk.gov.justice.laa.datauserapi.application.command.userprofile.DeleteUserProfileCommand;
import uk.gov.justice.laa.datauserapi.contracts.request.DeleteUserProfileRequest;

@Component
public class DeleteUserProfileMapper {

    public DeleteUserProfileCommand toCommand(DeleteUserProfileRequest request) {
        return new DeleteUserProfileCommand(request.userEntraObjectId(), request.userProfileId());
    }
}
