package uk.gov.justice.laa.datauserapi.application.command.handler;

import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import uk.gov.justice.laa.datauserapi.application.command.service.AppRoleMutationService;
import uk.gov.justice.laa.datauserapi.application.command.service.RoleMutationCompletionService;
import uk.gov.justice.laa.datauserapi.application.command.userprofile.UpdateAppRolesCommand;
import uk.gov.justice.laa.datauserapi.contracts.response.UpdateAppRolesResult;
import uk.gov.justice.laa.datauserapi.dto.AuthenticatedEntraUser;

@Component
@Transactional(propagation = Propagation.NOT_SUPPORTED)
public class UpdateAppRolesHandler implements CommandHandler<UpdateAppRolesCommand, UpdateAppRolesResult> {
    private final AppRoleMutationService service;
    private final RoleMutationCompletionService completionService;

    public UpdateAppRolesHandler(AppRoleMutationService service, RoleMutationCompletionService completionService) {
        this.service = service;
        this.completionService = completionService;
    }

    @Override
    public UpdateAppRolesResult handle(UpdateAppRolesCommand command, AuthenticatedEntraUser actor) {
        return completionService.complete(service.update(command, actor), actor);
    }
}
