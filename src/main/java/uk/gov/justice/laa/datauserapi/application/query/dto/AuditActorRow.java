package uk.gov.justice.laa.datauserapi.application.query.dto;

import java.util.UUID;

/** Maps an actor's internal {@code entra_user.id}, as stored on audit rows, to their Entra object id. */
public record AuditActorRow(UUID id, String entraOid) {
}
