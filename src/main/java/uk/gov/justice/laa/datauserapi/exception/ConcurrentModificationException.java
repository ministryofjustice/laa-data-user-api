package uk.gov.justice.laa.datauserapi.exception;

/**
 * Raised when a request attempts to modify an application resource that was concurrently
 * modified by another request. The client must retry the operation with the current state.
 */
public class ConcurrentModificationException extends RuntimeException implements ExceptionGroup {

    private static final String MESSAGE = "The application was modified by another request. Please retry.";

    public ConcurrentModificationException() {
        super(MESSAGE);
    }

    @Override
    public String groupName() {
        return "concurrent_modification";
    }
}
