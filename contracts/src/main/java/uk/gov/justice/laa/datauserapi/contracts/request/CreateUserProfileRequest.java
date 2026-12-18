package uk.gov.justice.laa.datauserapi.contracts.request;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.util.List;
import java.util.UUID;

public record CreateUserProfileRequest(
        @NotNull UUID userEntraObjectId,
        @NotNull UUID firmId,
        Boolean unrestrictedOfficeAccess,
        @Size(max = 500) List<@NotNull UUID> appRoleIds,
        @Size(max = 100) List<@NotNull UUID> officeIds
) {
}
