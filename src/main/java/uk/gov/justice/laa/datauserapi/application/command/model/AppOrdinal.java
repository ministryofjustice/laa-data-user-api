package uk.gov.justice.laa.datauserapi.application.command.model;

import java.util.UUID;

public record AppOrdinal(UUID appId, int ordinal) {
}
