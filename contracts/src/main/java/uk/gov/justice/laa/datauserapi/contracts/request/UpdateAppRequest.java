package uk.gov.justice.laa.datauserapi.contracts.request;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

import java.util.UUID;

/**
 * Updates an app's metadata. {@code appId} is the internal SiLAS app ID. {@code description} and
 * {@code active} are optional: omitted fields are left unchanged, while an explicit {@code false} for
 * {@code active} is applied. A present-but-blank {@code description} is invalid.
 */
public record UpdateAppRequest(
        @NotNull UUID appId,
        @Size(min = 1, max = 255, message = "Application description must be between 1 and 255 characters")
        @Pattern(regexp = "(?s).*\\P{javaWhitespace}.*", message = "Application description must not be blank")
        String description,
        Boolean active
) {
}
