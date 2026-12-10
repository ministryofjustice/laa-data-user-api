package uk.gov.justice.laa.datauserapi.exception;

public class RoleManagementValidationException extends RuntimeException
        implements LaaDataApiException<RoleManagementValidationException.Reason> {
    public enum Reason {
        INVALID_SELECTION
    }

    public RoleManagementValidationException() {
        super("The role management request is invalid.");
    }

    @Override
    public String groupName() {
        return "role_management_validation";
    }

    @Override
    public Reason reason() {
        return Reason.INVALID_SELECTION;
    }
}
