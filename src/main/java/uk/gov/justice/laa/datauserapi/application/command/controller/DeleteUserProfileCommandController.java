package uk.gov.justice.laa.datauserapi.application.command.controller;

import jakarta.validation.Valid;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import uk.gov.justice.laa.datauserapi.application.command.handler.DeleteUserProfileHandler;
import uk.gov.justice.laa.datauserapi.application.command.mapper.DeleteUserProfileMapper;
import uk.gov.justice.laa.datauserapi.contracts.request.DeleteUserProfileRequest;
import uk.gov.justice.laa.datauserapi.contracts.response.CommandResult;
import uk.gov.justice.laa.datauserapi.dto.AuthenticatedEntraUser;
import uk.gov.justice.laa.datauserapi.security.RequiresAdminScope;

@RestController
@RequestMapping("/api/v1/commands/user-profiles")
@RequiresAdminScope
public class DeleteUserProfileCommandController {

    private final DeleteUserProfileHandler handler;
    private final DeleteUserProfileMapper mapper;

    public DeleteUserProfileCommandController(DeleteUserProfileHandler handler, DeleteUserProfileMapper mapper) {
        this.handler = handler;
        this.mapper = mapper;
    }

    @PostMapping("/delete")
    public ResponseEntity<CommandResult> deleteProfile(
            @Valid @RequestBody DeleteUserProfileRequest request,
            @AuthenticationPrincipal AuthenticatedEntraUser actor) {
        return ResponseEntity.ok(handler.handle(mapper.toCommand(request), actor));
    }
}
