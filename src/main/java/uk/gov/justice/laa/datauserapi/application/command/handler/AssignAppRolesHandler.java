package uk.gov.justice.laa.datauserapi.application.command.handler;

import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import uk.gov.justice.laa.datauserapi.application.command.service.AppRoleMutationService;
import uk.gov.justice.laa.datauserapi.application.command.service.RoleMutationCompletionService;
import uk.gov.justice.laa.datauserapi.application.command.userprofile.AssignAppRolesCommand;
import uk.gov.justice.laa.datauserapi.contracts.response.CommandResult;
import uk.gov.justice.laa.datauserapi.dto.AuthenticatedEntraUser;

@Component
@Transactional(propagation = Propagation.NOT_SUPPORTED)
public class AssignAppRolesHandler implements CommandHandler<AssignAppRolesCommand, CommandResult> {
    private final AppRoleMutationService service;
    private final RoleMutationCompletionService completionService;

    public AssignAppRolesHandler(AppRoleMutationService service, RoleMutationCompletionService completionService) {
        this.service = service;
        this.completionService = completionService;
    }

    @Override
    public CommandResult handle(AssignAppRolesCommand command, AuthenticatedEntraUser actor) {
        return completionService.completeCommand(service.assign(command, actor), actor);
    }
}
