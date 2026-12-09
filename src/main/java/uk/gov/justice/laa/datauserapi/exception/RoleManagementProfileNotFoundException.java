package uk.gov.justice.laa.datauserapi.exception;

import java.util.UUID;

public class RoleManagementProfileNotFoundException extends ResourceNotFoundException {
    public RoleManagementProfileNotFoundException(UUID profileId) {
        super("User profile not found with ID: " + profileId);
    }

    @Override
    public String groupName() {
        return "role_management_profile_not_found";
    }
}
