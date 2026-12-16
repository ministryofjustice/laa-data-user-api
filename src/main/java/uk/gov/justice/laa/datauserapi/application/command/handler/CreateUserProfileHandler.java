package uk.gov.justice.laa.datauserapi.application.command.handler;

import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import uk.gov.justice.laa.datauserapi.application.command.service.CreateUserProfileService;
import uk.gov.justice.laa.datauserapi.application.command.userprofile.CreateUserProfileCommand;
import uk.gov.justice.laa.datauserapi.contracts.response.CreateUserProfileResponse;
import uk.gov.justice.laa.datauserapi.dto.AuthenticatedEntraUser;

@Component
public class CreateUserProfileHandler implements CommandHandler<CreateUserProfileCommand, CreateUserProfileResponse> {

    private final CreateUserProfileService service;

    public CreateUserProfileHandler(CreateUserProfileService service) {
        this.service = service;
    }

    @Override
    // Tech Services is called during the flow, so no transaction may span it; local writes use short transactions.
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    public CreateUserProfileResponse handle(CreateUserProfileCommand command, AuthenticatedEntraUser actor) {
        return service.create(command, actor);
    }
}
