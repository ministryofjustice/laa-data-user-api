package uk.gov.justice.laa.datauserapi.contracts.request;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.util.List;
import java.util.UUID;

public record UpdateAppRolesRequest(
        @NotNull UUID userProfileId,
        @NotNull @Size(max = 100) List<@NotNull @Valid AppRoleAssignment> appsAndRoles
) {}
