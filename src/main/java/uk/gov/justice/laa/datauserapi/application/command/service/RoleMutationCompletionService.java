package uk.gov.justice.laa.datauserapi.application.command.service;

import static net.logstash.logback.argument.StructuredArguments.kv;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.core.task.TaskRejectedException;
import org.springframework.stereotype.Service;
import uk.gov.justice.laa.datauserapi.application.command.dto.RoleMutationOutcome;
import uk.gov.justice.laa.datauserapi.contracts.response.CommandResult;
import uk.gov.justice.laa.datauserapi.contracts.response.UpdateAppRolesResult;
import uk.gov.justice.laa.datauserapi.dto.AuthenticatedEntraUser;
import uk.gov.justice.laa.datauserapi.exception.ExceptionLogFields;

@Service
@Slf4j
@RequiredArgsConstructor
public class RoleMutationCompletionService {
    private final CcmsRoleChangeDeliveryService ccmsRoleChangeDeliveryService;

    public UpdateAppRolesResult complete(RoleMutationOutcome outcome, AuthenticatedEntraUser actor) {
        if (outcome.ccmsRoleChange() == null) {
            return outcome.result();
        }
        try {
            ccmsRoleChangeDeliveryService.deliver(outcome.ccmsRoleChange(), actor.entraOid());
            return new UpdateAppRolesResult(true, "Application roles updated; CCMS synchronisation is pending.",
                    outcome.result().appRoles());
        } catch (TaskRejectedException ex) {
            log.warn("CCMS role synchronisation could not be queued",
                    ExceptionLogFields.exceptionGroup(ex), ExceptionLogFields.exceptionReason(ex),
                    kv("actorEntraOid", actor.entraOid()), ex);
            return new UpdateAppRolesResult(true,
                    "Application roles updated; CCMS synchronisation could not be queued.",
                    outcome.result().appRoles());
        }
    }

    public CommandResult completeCommand(RoleMutationOutcome outcome, AuthenticatedEntraUser actor) {
        UpdateAppRolesResult result = complete(outcome, actor);
        return CommandResult.success(result.message());
    }
}
