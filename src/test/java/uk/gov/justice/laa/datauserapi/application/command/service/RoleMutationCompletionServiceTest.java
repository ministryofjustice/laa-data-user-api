package uk.gov.justice.laa.datauserapi.application.command.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.mockito.Mockito.doThrow;

import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.time.LocalDateTime;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.core.task.TaskRejectedException;
import uk.gov.justice.laa.datauserapi.application.command.dto.RoleMutationOutcome;
import uk.gov.justice.laa.datauserapi.application.command.dto.CcmsRoleChangeRequest;
import uk.gov.justice.laa.datauserapi.contracts.response.AppRoleViewList;
import uk.gov.justice.laa.datauserapi.contracts.response.CommandResult;
import uk.gov.justice.laa.datauserapi.contracts.response.UpdateAppRolesResult;
import uk.gov.justice.laa.datauserapi.dto.AuthenticatedEntraUser;

@ExtendWith(MockitoExtension.class)
class RoleMutationCompletionServiceTest {
    @Mock
    private CcmsRoleChangeDeliveryService deliveryService;

    @Test
    void rejectedCcmsEnqueueKeepsSuccessfulRoleUpdateResponse() {
        RoleMutationCompletionService completionService = new RoleMutationCompletionService(deliveryService);
        AuthenticatedEntraUser actor = AuthenticatedEntraUser.builder().entraOid("actor-oid").build();
        AppRoleViewList roles = new AppRoleViewList(List.of());
        CcmsRoleChangeRequest request = request();
        doThrow(new TaskRejectedException("queue full")).when(deliveryService).deliver(request, "actor-oid");

        UpdateAppRolesResult result = completionService.complete(
                new RoleMutationOutcome(new UpdateAppRolesResult(true, "updated", roles), request), actor);

        assertThat(result.success()).isTrue();
        assertThat(result.message()).contains("could not be queued");
        assertThat(result.appRoles()).isSameAs(roles);
        verify(deliveryService).deliver(request, "actor-oid");
    }

    @Test
    void commandResponseUsesCommandResultWhenCcmsEnqueueIsRejected() {
        RoleMutationCompletionService completionService = new RoleMutationCompletionService(deliveryService);
        AuthenticatedEntraUser actor = AuthenticatedEntraUser.builder().entraOid("actor-oid").build();
        CcmsRoleChangeRequest request = request();
        doThrow(new TaskRejectedException("queue full")).when(deliveryService).deliver(request, "actor-oid");

        CommandResult result = completionService.completeCommand(
                new RoleMutationOutcome(new UpdateAppRolesResult(true, "updated", new AppRoleViewList(List.of())),
                        request), actor);

        assertThat(result.success()).isTrue();
        assertThat(result.message()).contains("could not be queued");
    }

    private CcmsRoleChangeRequest request() {
        return new CcmsRoleChangeRequest(UUID.randomUUID(), Set.of(UUID.randomUUID()), LocalDateTime.now(), true);
    }
}
