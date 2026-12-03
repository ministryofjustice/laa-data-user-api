package uk.gov.justice.laa.datauserapi.contracts.response;

import com.fasterxml.jackson.annotation.JsonInclude;

import java.util.UUID;

@JsonInclude(JsonInclude.Include.NON_NULL)
public record CreateUserProfileResult(boolean success, UUID userProfileId) {
    public static CreateUserProfileResult created(UUID userProfileId) {
        return new CreateUserProfileResult(true, userProfileId);
    }
}
