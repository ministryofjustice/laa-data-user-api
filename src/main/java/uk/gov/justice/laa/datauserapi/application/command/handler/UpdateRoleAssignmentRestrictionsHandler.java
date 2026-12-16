package uk.gov.justice.laa.datauserapi.application.command.handler;

import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import uk.gov.justice.laa.datauserapi.application.command.approle.UpdateRoleAssignmentRestrictionsCommand;
import uk.gov.justice.laa.datauserapi.application.command.service.RoleAssignmentRestrictionCommandService;
import uk.gov.justice.laa.datauserapi.contracts.response.CommandResult;
import uk.gov.justice.laa.datauserapi.dto.AuthenticatedEntraUser;

@Component
public class UpdateRoleAssignmentRestrictionsHandler
        implements CommandHandler<UpdateRoleAssignmentRestrictionsCommand, CommandResult> {

    private final RoleAssignmentRestrictionCommandService service;

    public UpdateRoleAssignmentRestrictionsHandler(RoleAssignmentRestrictionCommandService service) {
        this.service = service;
    }

    @Override
    @Transactional
    public CommandResult handle(UpdateRoleAssignmentRestrictionsCommand command, AuthenticatedEntraUser actor) {
        return service.updateRestrictions(command, actor);
    }
}
