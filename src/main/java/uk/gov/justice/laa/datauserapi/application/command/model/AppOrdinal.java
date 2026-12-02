package uk.gov.justice.laa.datauserapi.application.command.model;

import java.util.UUID;

/** Internal domain representation of an app and its new zero-based display position. */
public record AppOrdinal(UUID appId, int ordinal) {
}
