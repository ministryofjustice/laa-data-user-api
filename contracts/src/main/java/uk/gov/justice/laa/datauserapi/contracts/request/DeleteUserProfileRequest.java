package uk.gov.justice.laa.datauserapi.contracts.request;

import jakarta.validation.constraints.NotNull;

import java.util.UUID;

public record DeleteUserProfileRequest(
        @NotNull UUID userEntraObjectId,
        @NotNull UUID userProfileId
) {
}
