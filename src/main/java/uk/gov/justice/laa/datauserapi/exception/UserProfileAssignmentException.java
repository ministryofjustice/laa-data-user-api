package uk.gov.justice.laa.datauserapi.exception;

public class UserProfileAssignmentException
        extends RuntimeException implements LaaDataApiException<UserProfileAssignmentException.Reason> {

    public enum Reason {
        INVALID_ROLE,
        ROLE_USER_TYPE_RESTRICTION,
        ROLE_FIRM_TYPE_RESTRICTION,
        ROLE_ASSIGNMENT_RESTRICTION,
        INVALID_OFFICE,
        OFFICE_OUTSIDE_FIRM,
        CONFLICTING_OFFICE_ACCESS
    }

    private final Reason reason;

    public UserProfileAssignmentException(Reason reason) {
        super("The requested profile role or office assignments are invalid.");
        this.reason = java.util.Objects.requireNonNull(reason);
    }

    @Override
    public Reason reason() {
        return reason;
    }

    @Override
    public String groupName() {
        return "user_profile_assignment_invalid";
    }
}
