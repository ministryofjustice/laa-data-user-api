package uk.gov.justice.laa.datauserapi.application.command.handler;

import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import uk.gov.justice.laa.datauserapi.application.command.service.DeleteUserProfileService;
import uk.gov.justice.laa.datauserapi.application.command.userprofile.DeleteUserProfileCommand;
import uk.gov.justice.laa.datauserapi.contracts.response.CommandResult;
import uk.gov.justice.laa.datauserapi.dto.AuthenticatedEntraUser;

@Component
public class DeleteUserProfileHandler implements CommandHandler<DeleteUserProfileCommand, CommandResult> {

    private final DeleteUserProfileService service;

    public DeleteUserProfileHandler(DeleteUserProfileService service) {
        this.service = service;
    }

    @Override
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    public CommandResult handle(DeleteUserProfileCommand command, AuthenticatedEntraUser actor) {
        return service.delete(command, actor);
    }
}
