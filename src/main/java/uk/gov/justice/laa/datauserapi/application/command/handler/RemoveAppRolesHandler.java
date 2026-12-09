package uk.gov.justice.laa.datauserapi.application.command.handler;

import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import uk.gov.justice.laa.datauserapi.application.command.service.AppRoleMutationService;
import uk.gov.justice.laa.datauserapi.application.command.service.RoleMutationCompletionService;
import uk.gov.justice.laa.datauserapi.application.command.userprofile.RemoveAppRolesCommand;
import uk.gov.justice.laa.datauserapi.contracts.response.CommandResult;
import uk.gov.justice.laa.datauserapi.dto.AuthenticatedEntraUser;

@Component
@Transactional(propagation = Propagation.NOT_SUPPORTED)
public class RemoveAppRolesHandler implements CommandHandler<RemoveAppRolesCommand, CommandResult> {
    private final AppRoleMutationService service;
    private final RoleMutationCompletionService completionService;

    public RemoveAppRolesHandler(AppRoleMutationService service, RoleMutationCompletionService completionService) {
        this.service = service;
        this.completionService = completionService;
    }

    @Override
    public CommandResult handle(RemoveAppRolesCommand command, AuthenticatedEntraUser actor) {
        return completionService.completeCommand(service.remove(command, actor), actor);
    }
}
