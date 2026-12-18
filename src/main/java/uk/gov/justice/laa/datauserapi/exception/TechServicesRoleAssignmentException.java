package uk.gov.justice.laa.datauserapi.exception;

import org.springframework.http.HttpStatus;

import java.util.Objects;

public class TechServicesRoleAssignmentException
        extends RuntimeException implements LaaDataApiException<TechServicesRoleAssignmentException.Reason> {

    public enum Reason {
        DOWNSTREAM_TIMEOUT,
        DOWNSTREAM_UNAVAILABLE,
        UNEXPECTED_RESPONSE
    }

    private final HttpStatus status;
    private final Reason reason;

    public TechServicesRoleAssignmentException(HttpStatus status, Reason reason, Throwable cause) {
        super("Tech Services could not update the user's security groups.", cause);
        this.status = Objects.requireNonNull(status);
        this.reason = Objects.requireNonNull(reason);
    }

    public HttpStatus status() {
        return status;
    }

    @Override
    public Reason reason() {
        return reason;
    }

    @Override
    public String groupName() {
        return "tech_services_role_assignment";
    }
}
