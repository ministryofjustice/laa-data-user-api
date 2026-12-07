package uk.gov.justice.laa.datauserapi.security.opa.usersearch;

import java.util.UUID;

/**
 * The actor facts the {@code filters.user_search_include} Rego rule evaluates against. These
 * mirror the visibility fields already computed by {@code UserSearchService} (actor user type and
 * view permissions); OPA only needs to know facts about the actor; per-row facts are declared as
 * the rule's unknowns and are supplied by OPA's compiled filter, never by the application.
 */
public record UserSearchVisibilityActor(
        boolean actorInternal,
        boolean actorExternal,
        boolean canViewInternalUsers,
        boolean canViewExternalUsers,
        UUID firmId) {
}
