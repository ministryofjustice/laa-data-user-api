package uk.gov.justice.laa.datauserapi.security.opa.usersearch;

/**
 * The outcome of asking OPA which {@code EntraUser} rows the current actor may see on the
 * user search query, as returned by the {@code filters.user_search_include} compile rule.
 */
public sealed interface UserSearchVisibilityFilter {

    /** OPA determined every row is visible; no filter predicate need be applied. */
    record AllowAll() implements UserSearchVisibilityFilter {
    }

    /** OPA determined no row is visible; the query must not be executed. */
    record DenyAll() implements UserSearchVisibilityFilter {
    }

    /** OPA determined visibility depends on row data; {@code query} must be applied as a filter. */
    record Conditional(UcastNode query) implements UserSearchVisibilityFilter {
    }
}
