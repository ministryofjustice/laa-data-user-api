package uk.gov.justice.laa.datauserapi.application.command.service;

import org.springframework.stereotype.Service;
import uk.gov.justice.laa.datauserapi.application.command.userprofile.DeleteUserProfileCommand;
import uk.gov.justice.laa.datauserapi.contracts.response.CommandResult;
import uk.gov.justice.laa.datauserapi.dto.AuthenticatedEntraUser;
import uk.gov.justice.laa.datauserapi.exception.DeleteUserProfileUnavailableException;

@Service
public class DeleteUserProfileService {

    public CommandResult delete(DeleteUserProfileCommand command, AuthenticatedEntraUser actor) {
        throw new DeleteUserProfileUnavailableException();
    }
}
