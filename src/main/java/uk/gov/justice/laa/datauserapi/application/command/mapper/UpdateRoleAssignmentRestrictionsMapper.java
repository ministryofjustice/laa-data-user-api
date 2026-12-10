package uk.gov.justice.laa.datauserapi.application.command.mapper;

import java.util.LinkedHashSet;
import java.util.Set;
import java.util.UUID;

import org.springframework.stereotype.Component;

import uk.gov.justice.laa.datauserapi.application.command.approle.UpdateRoleAssignmentRestrictionsCommand;
import uk.gov.justice.laa.datauserapi.contracts.request.UpdateRoleAssignmentRestrictionsRequest;

@Component
public class UpdateRoleAssignmentRestrictionsMapper {

    public UpdateRoleAssignmentRestrictionsCommand toCommand(UpdateRoleAssignmentRestrictionsRequest request) {
        Set<UUID> assigningRoleIds = request.assigningRoleIds() == null
                ? Set.of()
                : new LinkedHashSet<>(request.assigningRoleIds());
        return UpdateRoleAssignmentRestrictionsCommand.builder()
                .assignableRoleId(request.assignableRoleId())
                .assigningRoleIds(assigningRoleIds)
                .build();
    }
}
