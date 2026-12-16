package uk.gov.justice.laa.datauserapi.application.command.controller;

import static net.logstash.logback.argument.StructuredArguments.kv;

import jakarta.validation.Valid;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import uk.gov.justice.laa.datauserapi.application.command.approle.UpdateRoleAssignmentRestrictionsCommand;
import uk.gov.justice.laa.datauserapi.application.command.handler.UpdateRoleAssignmentRestrictionsHandler;
import uk.gov.justice.laa.datauserapi.application.command.mapper.UpdateRoleAssignmentRestrictionsMapper;
import uk.gov.justice.laa.datauserapi.contracts.request.UpdateRoleAssignmentRestrictionsRequest;
import uk.gov.justice.laa.datauserapi.contracts.response.CommandResult;
import uk.gov.justice.laa.datauserapi.dto.AuthenticatedEntraUser;
import uk.gov.justice.laa.datauserapi.security.RequiresAdminScope;

@Slf4j
@RestController
@RequiresAdminScope
@RequestMapping("/api/v1/commands/role-assignments")
public class RoleAssignmentCommandController {

    private final UpdateRoleAssignmentRestrictionsHandler updateRoleAssignmentRestrictionsHandler;
    private final UpdateRoleAssignmentRestrictionsMapper updateRoleAssignmentRestrictionsMapper;

    public RoleAssignmentCommandController(
            UpdateRoleAssignmentRestrictionsHandler updateRoleAssignmentRestrictionsHandler,
            UpdateRoleAssignmentRestrictionsMapper updateRoleAssignmentRestrictionsMapper) {
        this.updateRoleAssignmentRestrictionsHandler = updateRoleAssignmentRestrictionsHandler;
        this.updateRoleAssignmentRestrictionsMapper = updateRoleAssignmentRestrictionsMapper;
    }

    @PostMapping("/update-restrictions")
    public ResponseEntity<CommandResult> updateRestrictions(
            @Valid @RequestBody UpdateRoleAssignmentRestrictionsRequest request,
            @AuthenticationPrincipal AuthenticatedEntraUser authenticatedUser) {
        log.info("Processing role assignment restrictions update",
                kv("assignableRoleId", request.assignableRoleId()),
                kv("actorEntraOid", authenticatedUser.entraOid()));
        UpdateRoleAssignmentRestrictionsCommand command = updateRoleAssignmentRestrictionsMapper.toCommand(request);
        CommandResult result = updateRoleAssignmentRestrictionsHandler.handle(command, authenticatedUser);
        return ResponseEntity.ok(result);
    }
}
