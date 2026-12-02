package uk.gov.justice.laa.datauserapi.contracts.request;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.PositiveOrZero;

import java.util.UUID;

/** An app and its new zero-based display position. */
public record AppOrdinalRequest(
        @NotNull UUID appId,
        @PositiveOrZero int ordinal
) {
}
