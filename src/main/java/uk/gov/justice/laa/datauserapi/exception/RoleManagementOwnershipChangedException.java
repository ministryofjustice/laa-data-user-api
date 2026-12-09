package uk.gov.justice.laa.datauserapi.exception;

import java.util.UUID;

public class RoleManagementOwnershipChangedException extends RuntimeException implements ExceptionGroup {
    public RoleManagementOwnershipChangedException(UUID profileId) {
        super("User profile ownership changed while locking profile ID: " + profileId);
    }

    @Override
    public String groupName() {
        return "role_management_ownership_changed";
    }
}
