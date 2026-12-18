package uk.gov.justice.laa.datauserapi.application.command.mapper;

import org.springframework.stereotype.Component;
import uk.gov.justice.laa.datauserapi.application.command.userprofile.CreateUserProfileCommand;
import uk.gov.justice.laa.datauserapi.contracts.request.CreateUserProfileRequest;

@Component
public class CreateUserProfileMapper {

    public CreateUserProfileCommand toCommand(CreateUserProfileRequest request) {
        return new CreateUserProfileCommand(
                request.userEntraObjectId(),
                request.firmId(),
                request.unrestrictedOfficeAccess(),
                request.appRoleIds(),
                request.officeIds());
    }
}
