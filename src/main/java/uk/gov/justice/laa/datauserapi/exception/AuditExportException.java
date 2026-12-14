package uk.gov.justice.laa.datauserapi.exception;

public class AuditExportException extends RuntimeException implements ExceptionGroup {

    public AuditExportException(String message, Throwable cause) {
        super(message, cause);
    }

    @Override
    public String groupName() {
        return "audit_user_export";
    }
}
