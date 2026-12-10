package uk.gov.justice.laa.datauserapi.application.command.handler;

import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;
import uk.gov.justice.laa.datauserapi.application.command.app.ReorderAppsCommand;
import uk.gov.justice.laa.datauserapi.application.command.service.AppMetadataService;
import uk.gov.justice.laa.datauserapi.contracts.response.CommandResult;
import uk.gov.justice.laa.datauserapi.dto.AuthenticatedEntraUser;

@Component
public class ReorderAppsHandler implements CommandHandler<ReorderAppsCommand, CommandResult> {

    private final AppMetadataService service;

    public ReorderAppsHandler(AppMetadataService service) {
        this.service = service;
    }

    @Override
    @Transactional
    public CommandResult handle(ReorderAppsCommand command, AuthenticatedEntraUser actor) {
        return service.reorderApps(command, actor);
    }
}
