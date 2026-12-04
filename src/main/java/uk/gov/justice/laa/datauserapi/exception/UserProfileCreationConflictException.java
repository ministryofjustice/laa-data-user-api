package uk.gov.justice.laa.datauserapi.exception;

public class UserProfileCreationConflictException
        extends RuntimeException implements LaaDataApiException<UserProfileCreationConflictException.Reason> {

    public enum Reason {
        DUPLICATE_PROFILE,
        USER_NOT_MULTI_FIRM
    }

    private final Reason reason;

    public UserProfileCreationConflictException(Reason reason) {
        super("The user profile cannot be created because the target state conflicts with the request.");
        this.reason = java.util.Objects.requireNonNull(reason);
    }

    @Override
    public Reason reason() {
        return reason;
    }

    @Override
    public String groupName() {
        return "user_profile_creation_conflict";
    }
}
