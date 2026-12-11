package uk.gov.justice.laa.datauserapi.exception;

public class DeleteUserProfileUnavailableException extends RuntimeException implements ExceptionGroup {

    public DeleteUserProfileUnavailableException() {
        super("Profile deletion is unavailable until cross-request coordination is implemented.");
    }

    @Override
    public String groupName() {
        return "user_profile_deletion_unavailable";
    }
}
