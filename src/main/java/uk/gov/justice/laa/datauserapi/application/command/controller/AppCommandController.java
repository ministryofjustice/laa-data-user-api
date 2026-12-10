package uk.gov.justice.laa.datauserapi.application.command.controller;

import jakarta.validation.Valid;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import uk.gov.justice.laa.datauserapi.application.command.handler.ReorderAppsHandler;
import uk.gov.justice.laa.datauserapi.application.command.handler.UpdateAppHandler;
import uk.gov.justice.laa.datauserapi.application.command.mapper.AppMetadataMapper;
import uk.gov.justice.laa.datauserapi.contracts.request.ReorderAppsRequest;
import uk.gov.justice.laa.datauserapi.contracts.request.UpdateAppRequest;
import uk.gov.justice.laa.datauserapi.contracts.response.CommandResult;
import uk.gov.justice.laa.datauserapi.dto.AuthenticatedEntraUser;
import uk.gov.justice.laa.datauserapi.security.RequiresAdminScope;

@RestController
@RequestMapping("/api/v1/commands/apps")
@RequiresAdminScope
public class AppCommandController {

    private final UpdateAppHandler updateAppHandler;
    private final ReorderAppsHandler reorderAppsHandler;
    private final AppMetadataMapper mapper;

    public AppCommandController(
            UpdateAppHandler updateAppHandler,
            ReorderAppsHandler reorderAppsHandler,
            AppMetadataMapper mapper) {
        this.updateAppHandler = updateAppHandler;
        this.reorderAppsHandler = reorderAppsHandler;
        this.mapper = mapper;
    }

    @PostMapping("/update")
    public ResponseEntity<CommandResult> updateApp(
            @Valid @RequestBody UpdateAppRequest request,
            @AuthenticationPrincipal AuthenticatedEntraUser authenticatedUser) {
        CommandResult result = updateAppHandler.handle(mapper.toUpdateAppCommand(request), authenticatedUser);
        return ResponseEntity.ok(result);
    }

    @PostMapping("/reorder")
    public ResponseEntity<CommandResult> reorderApps(
            @Valid @RequestBody ReorderAppsRequest request,
            @AuthenticationPrincipal AuthenticatedEntraUser authenticatedUser) {
        CommandResult result = reorderAppsHandler.handle(mapper.toReorderAppsCommand(request), authenticatedUser);
        return ResponseEntity.ok(result);
    }
}
