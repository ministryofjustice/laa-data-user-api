package uk.gov.justice.laa.datauserapi.contracts.request;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.util.List;
import java.util.UUID;

public record AppRoleAssignment(
        @NotNull UUID appId,
        @NotNull @Size(max = 100) List<@NotNull UUID> appRoleIds
) {}
