package filters

import future.keywords.if

# Row-level visibility filter for the user search query (GET /api/v1/queries/users).
#
# An actor may see a row (an EntraUser joined to one of its UserProfiles) when any of
# the following hold:
#   1. the actor is internal, holds VIEW_INTERNAL_USER, and the row is an internal profile;
#   2. the actor is internal, holds VIEW_EXTERNAL_USER, and the row is an external profile;
#   3. the actor is external, holds VIEW_EXTERNAL_USER, and the external profile's firm matches
#      the actor's firm. For multi-firm users that profile must also be active.
#
# Profile-less rows (an EntraUser with no UserProfile at all) are never included: this search
# returns user profiles, and UserProfileSummaryView has nothing to describe for such a row.
#
# `input.actor` carries facts already known to the application (the caller's user type,
# view permissions, and firm). `input.row` is declared unknown: OPA compiles this rule into a
# UCAST filter expressed in terms of the per-row facts below, which the application translates
# into a JPA Specification and applies to the database query.

# METADATA
# scope: document
# compile:
#   unknowns:
#     - input.row
default user_search_include := false

user_search_include if {
    input.actor.actor_internal
    input.actor.can_view_internal_users
    input.row.user_type == "INTERNAL"
}

user_search_include if {
    input.actor.actor_external
    input.actor.can_view_external_users
    input.actor.firm_id != null
    input.row.user_type == "EXTERNAL"
    input.row.firm_id == input.actor.firm_id
    external_profile_visible
}

external_profile_visible if {
    input.row.multi_firm_user == false
}

external_profile_visible if {
    input.row.multi_firm_user == true
    input.row.active_profile == true
}

user_search_include if {
    input.actor.actor_internal
    input.actor.can_view_external_users
    input.row.user_type == "EXTERNAL"
}
