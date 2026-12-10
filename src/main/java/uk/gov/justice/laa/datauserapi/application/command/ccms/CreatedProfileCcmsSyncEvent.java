package uk.gov.justice.laa.datauserapi.application.command.ccms;

import java.util.UUID;

public record CreatedProfileCcmsSyncEvent(UUID userProfileId, String actorOid) {
}
