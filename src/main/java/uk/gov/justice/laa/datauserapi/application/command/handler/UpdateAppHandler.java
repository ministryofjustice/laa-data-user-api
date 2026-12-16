package uk.gov.justice.laa.datauserapi.application.command.handler;

import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;
import uk.gov.justice.laa.datauserapi.application.command.app.UpdateAppCommand;
import uk.gov.justice.laa.datauserapi.application.command.service.AppMetadataService;
import uk.gov.justice.laa.datauserapi.contracts.response.CommandResult;
import uk.gov.justice.laa.datauserapi.dto.AuthenticatedEntraUser;

@Component
public class UpdateAppHandler implements CommandHandler<UpdateAppCommand, CommandResult> {

    private final AppMetadataService service;

    public UpdateAppHandler(AppMetadataService service) {
        this.service = service;
    }

    @Override
    @Transactional
    public CommandResult handle(UpdateAppCommand command, AuthenticatedEntraUser actor) {
        return service.updateApp(command, actor);
    }
}
