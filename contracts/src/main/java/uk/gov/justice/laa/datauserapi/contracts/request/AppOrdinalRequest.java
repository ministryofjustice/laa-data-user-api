package uk.gov.justice.laa.datauserapi.contracts.request;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.PositiveOrZero;

import java.util.UUID;

public record AppOrdinalRequest(
        @NotNull UUID appId,
        @PositiveOrZero int ordinal
) {
}
