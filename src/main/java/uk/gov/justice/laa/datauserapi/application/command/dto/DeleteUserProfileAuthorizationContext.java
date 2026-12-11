package uk.gov.justice.laa.datauserapi.application.command.dto;

import uk.gov.justice.laa.datauserapi.contracts.domain.UserType;

import java.util.UUID;

public record DeleteUserProfileAuthorizationContext(
        boolean profileExists,
        boolean belongsToRequestedUser,
        UserType profileType,
        UUID firmId
) {
    public static DeleteUserProfileAuthorizationContext missing() {
        return new DeleteUserProfileAuthorizationContext(false, false, null, null);
    }
}
