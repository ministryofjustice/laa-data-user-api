package uk.gov.justice.laa.datauserapi.application.command.dto;

/**
 * Trusted, authorization-relevant facts about a user's profiles at a point in time. Two reads of
 * this shape (one unlocked, one row-locked) are compared for equality to detect whether the state
 * an authorization decision was made against has since changed.
 */
public record SetActiveProfileFacts(SetActiveProfileContext context, boolean activeExternal, boolean multiFirmUser) {
}

