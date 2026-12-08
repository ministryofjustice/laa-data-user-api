package uk.gov.justice.laa.datauserapi.exception;

/**
 * Thrown when the user/profile state re-read under the pessimistic lock no longer matches the
 * facts that the authorization decision (legacy and/or OPA) was made against, so the earlier
 * decision can no longer be trusted and the write is rejected rather than applied against stale
 * facts.
 */
public class ActiveProfileConflictException extends RuntimeException implements ExceptionGroup {

    public ActiveProfileConflictException() {
        super("Active profile authorization facts changed before the protected update");
    }

    @Override
    public String groupName() {
        return "active_profile_conflict";
    }
}
