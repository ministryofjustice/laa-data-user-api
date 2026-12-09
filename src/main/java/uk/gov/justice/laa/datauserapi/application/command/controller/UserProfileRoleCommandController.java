package uk.gov.justice.laa.datauserapi.application.command.controller;

import jakarta.validation.Valid;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import uk.gov.justice.laa.datauserapi.application.command.handler.AssignAppRolesHandler;
import uk.gov.justice.laa.datauserapi.application.command.handler.RemoveAppRolesHandler;
import uk.gov.justice.laa.datauserapi.application.command.handler.UpdateAppRolesHandler;
import uk.gov.justice.laa.datauserapi.application.command.userprofile.AssignAppRolesCommand;
import uk.gov.justice.laa.datauserapi.application.command.userprofile.RemoveAppRolesCommand;
import uk.gov.justice.laa.datauserapi.application.command.userprofile.UpdateAppRolesCommand;
import uk.gov.justice.laa.datauserapi.contracts.request.AssignAppRolesRequest;
import uk.gov.justice.laa.datauserapi.contracts.request.RemoveAppRolesRequest;
import uk.gov.justice.laa.datauserapi.contracts.request.UpdateAppRolesRequest;
import uk.gov.justice.laa.datauserapi.contracts.response.UpdateAppRolesResult;
import uk.gov.justice.laa.datauserapi.contracts.response.CommandResult;
import uk.gov.justice.laa.datauserapi.contracts.response.ProblemDetail;
import uk.gov.justice.laa.datauserapi.dto.AuthenticatedEntraUser;
import uk.gov.justice.laa.datauserapi.exception.RoleManagementRequestException;
import uk.gov.justice.laa.datauserapi.security.RequiresAdminScope;

@RestController
@RequestMapping("/api/v1/commands/user-profiles")
@RequiresAdminScope
public class UserProfileRoleCommandController {
    private final AssignAppRolesHandler assignHandler;
    private final RemoveAppRolesHandler removeHandler;
    private final UpdateAppRolesHandler updateHandler;

    public UserProfileRoleCommandController(AssignAppRolesHandler assignHandler,
                                            RemoveAppRolesHandler removeHandler,
                                            UpdateAppRolesHandler updateHandler) {
        this.assignHandler = assignHandler;
        this.removeHandler = removeHandler;
        this.updateHandler = updateHandler;
    }

    @PostMapping("/assign-app-roles")
    @Operation(summary = "Assign application roles to a user profile")
    @ApiResponses({
        @ApiResponse(responseCode = "200", description = "Application roles updated",
                content = @Content(schema = @Schema(implementation = CommandResult.class))),
        @ApiResponse(responseCode = "400", description = "The request structure is invalid",
                content = @Content(schema = @Schema(implementation = ProblemDetail.class))),
        @ApiResponse(responseCode = "404", description = "The user profile was not found",
                content = @Content(schema = @Schema(implementation = ProblemDetail.class))),
        @ApiResponse(responseCode = "409", description = "The profile changed during the request",
                content = @Content(schema = @Schema(implementation = ProblemDetail.class))),
        @ApiResponse(responseCode = "422", description = "The role selection is invalid",
                content = @Content(schema = @Schema(implementation = ProblemDetail.class))),
        @ApiResponse(responseCode = "403", description = "The actor is not authorised",
                content = @Content(schema = @Schema(implementation = ProblemDetail.class))),
        @ApiResponse(responseCode = "502", description = "Tech Services rejected the request",
                content = @Content(schema = @Schema(implementation = ProblemDetail.class))),
        @ApiResponse(responseCode = "503", description = "Tech Services is unavailable",
                content = @Content(schema = @Schema(implementation = ProblemDetail.class))),
        @ApiResponse(responseCode = "504", description = "Tech Services did not respond in time",
                content = @Content(schema = @Schema(implementation = ProblemDetail.class)))
    })
    public ResponseEntity<CommandResult> assignAppRoles(
            @Valid @RequestBody AssignAppRolesRequest request,
            @AuthenticationPrincipal AuthenticatedEntraUser actor) {
        Set<UUID> roleIds = new HashSet<>(request.appRoleIds());
        if (roleIds.size() != request.appRoleIds().size()) {
            throw new RoleManagementRequestException();
        }
        return ResponseEntity.ok(assignHandler.handle(
                new AssignAppRolesCommand(request.userProfileId(), roleIds), actor));
    }

    @PostMapping("/remove-app-roles")
    @Operation(summary = "Remove application roles from a user profile")
    @ApiResponses({
        @ApiResponse(responseCode = "200", description = "Application roles updated",
                content = @Content(schema = @Schema(implementation = CommandResult.class))),
        @ApiResponse(responseCode = "400", description = "The request structure is invalid",
                content = @Content(schema = @Schema(implementation = ProblemDetail.class))),
        @ApiResponse(responseCode = "404", description = "The user profile was not found",
                content = @Content(schema = @Schema(implementation = ProblemDetail.class))),
        @ApiResponse(responseCode = "409", description = "The profile changed during the request",
                content = @Content(schema = @Schema(implementation = ProblemDetail.class))),
        @ApiResponse(responseCode = "422", description = "The role selection is invalid",
                content = @Content(schema = @Schema(implementation = ProblemDetail.class))),
        @ApiResponse(responseCode = "403", description = "The actor is not authorised",
                content = @Content(schema = @Schema(implementation = ProblemDetail.class))),
        @ApiResponse(responseCode = "502", description = "Tech Services rejected the request",
                content = @Content(schema = @Schema(implementation = ProblemDetail.class))),
        @ApiResponse(responseCode = "503", description = "Tech Services is unavailable",
                content = @Content(schema = @Schema(implementation = ProblemDetail.class))),
        @ApiResponse(responseCode = "504", description = "Tech Services did not respond in time",
                content = @Content(schema = @Schema(implementation = ProblemDetail.class)))
    })
    public ResponseEntity<CommandResult> removeAppRoles(
            @Valid @RequestBody RemoveAppRolesRequest request,
            @AuthenticationPrincipal AuthenticatedEntraUser actor) {
        return ResponseEntity.ok(removeHandler.handle(new RemoveAppRolesCommand(
                request.userProfileId(), asSet(request.appIds()), asSet(request.appRoleIds())), actor));
    }

    @PostMapping("/update-app-roles")
    @Operation(summary = "Replace application roles on selected applications for a user profile")
    @ApiResponses({
        @ApiResponse(responseCode = "200", description = "Application roles updated",
                content = @Content(schema = @Schema(implementation = UpdateAppRolesResult.class))),
        @ApiResponse(responseCode = "400", description = "The request structure is invalid",
                content = @Content(schema = @Schema(implementation = ProblemDetail.class))),
        @ApiResponse(responseCode = "404", description = "The user profile was not found",
                content = @Content(schema = @Schema(implementation = ProblemDetail.class))),
        @ApiResponse(responseCode = "409", description = "The profile changed during the request",
                content = @Content(schema = @Schema(implementation = ProblemDetail.class))),
        @ApiResponse(responseCode = "422", description = "The role selection is invalid",
                content = @Content(schema = @Schema(implementation = ProblemDetail.class))),
        @ApiResponse(responseCode = "403", description = "The actor is not authorised",
                content = @Content(schema = @Schema(implementation = ProblemDetail.class))),
        @ApiResponse(responseCode = "502", description = "Tech Services rejected the request",
                content = @Content(schema = @Schema(implementation = ProblemDetail.class))),
        @ApiResponse(responseCode = "503", description = "Tech Services is unavailable",
                content = @Content(schema = @Schema(implementation = ProblemDetail.class))),
        @ApiResponse(responseCode = "504", description = "Tech Services did not respond in time",
                content = @Content(schema = @Schema(implementation = ProblemDetail.class)))
    })
    public ResponseEntity<UpdateAppRolesResult> updateAppRoles(
            @Valid @RequestBody UpdateAppRolesRequest request,
            @AuthenticationPrincipal AuthenticatedEntraUser actor) {
        Map<UUID, Set<UUID>> rolesByApp = new HashMap<>();
        request.appsAndRoles().forEach(assignment -> {
            Set<UUID> roleIds = new HashSet<>(assignment.appRoleIds());
            if (roleIds.size() != assignment.appRoleIds().size()
                    || rolesByApp.putIfAbsent(assignment.appId(), roleIds) != null) {
                throw new RoleManagementRequestException();
            }
        });
        return ResponseEntity.ok(updateHandler.handle(
                new UpdateAppRolesCommand(request.userProfileId(), rolesByApp), actor));
    }

    private Set<UUID> asSet(java.util.List<UUID> values) {
        if (values == null) {
            return null;
        }
        Set<UUID> ids = new HashSet<>(values);
        if (ids.size() != values.size()) {
            throw new RoleManagementRequestException();
        }
        return ids;
    }
}
