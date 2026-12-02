package uk.gov.justice.laa.datauserapi.contracts.request;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.util.List;

/**
 * Reorders apps in the catalogue. A full or partial list of {@code appId}/{@code ordinal} pairs may be
 * supplied; apps omitted from a partial request keep their existing ordinals. An empty list is a no-op.
 */
public record ReorderAppsRequest(
        @NotNull
        @Valid
        @Size(max = 100)
        List<@NotNull AppOrdinalRequest> appOrdinals
) {
}
