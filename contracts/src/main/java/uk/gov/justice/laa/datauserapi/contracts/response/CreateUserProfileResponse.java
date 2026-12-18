package uk.gov.justice.laa.datauserapi.contracts.response;

import com.fasterxml.jackson.annotation.JsonInclude;

import java.util.UUID;

@JsonInclude(JsonInclude.Include.NON_NULL)
public record CreateUserProfileResponse(boolean success, UUID userProfileId) {
    public static CreateUserProfileResponse created(UUID userProfileId) {
        return new CreateUserProfileResponse(true, userProfileId);
    }
}
