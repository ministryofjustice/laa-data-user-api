package uk.gov.justice.laa.datauserapi.application.query.dto;

import java.util.List;

/** The profiles of an account that the actor may see: those to return (capped, ordered) and the full visible count. */
public record AuditVisibleProfiles(List<AuditProfileRow> returned, int visibleCount) {
}
