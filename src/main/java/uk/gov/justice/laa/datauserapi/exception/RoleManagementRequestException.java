package uk.gov.justice.laa.datauserapi.exception;

public class RoleManagementRequestException extends RuntimeException
        implements LaaDataApiException<RoleManagementRequestException.Reason> {
    public enum Reason {
        DUPLICATE_SELECTION
    }

    public RoleManagementRequestException() {
        super("The role management request contains duplicate selections.");
    }

    @Override
    public String groupName() {
        return "role_management_request";
    }

    @Override
    public Reason reason() {
        return Reason.DUPLICATE_SELECTION;
    }
}
