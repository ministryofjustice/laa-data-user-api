package uk.gov.justice.laa.datauserapi.exception;

import org.springframework.http.HttpStatus;

public class RoleManagementDownstreamException extends RuntimeException
        implements LaaDataApiException<RoleManagementDownstreamException.Reason> {
    public enum Reason {
        TECH_SERVICES_FAILURE
    }

    private final HttpStatus status;

    public RoleManagementDownstreamException(HttpStatus status, Throwable cause) {
        super("Role update could not be completed by the identity provider.", cause);
        this.status = status;
    }

    public HttpStatus status() {
        return status;
    }

    @Override
    public String groupName() {
        return "role_management_downstream";
    }

    @Override
    public Reason reason() {
        return Reason.TECH_SERVICES_FAILURE;
    }
}
