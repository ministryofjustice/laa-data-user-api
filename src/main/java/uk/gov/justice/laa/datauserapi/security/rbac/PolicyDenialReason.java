package uk.gov.justice.laa.datauserapi.security.rbac;

import lombok.Getter;

/** Stable, measurable policy outcomes; descriptions are for human-readable logs. */
@Getter
public enum PolicyDenialReason {
    POLICY_DENIED("policy denied"),
    ACTOR_NOT_ACTIVE_INTERNAL_USER("actor must have an active internal profile"),
    ACTOR_NOT_ACTIVE("actor account is not active"),
    ACTOR_NO_VIEW_PERMISSION("actor has no permission to view users"),
    SELF_TARGET_NOT_ALLOWED("actor cannot act on their own account"),
    PROVIDER_ADMIN_NO_ACTIVE_FIRM("provider admin has no active firm"),
    TARGET_USER_INTERNAL("target user is an internal user"),
    TARGET_PROFILE_INTERNAL("target profile belongs to an internal user"),
    TARGET_USER_NOT_DEACTIVATED("target user is not deactivated"),
    REACTIVATION_NOT_ALLOWED_FOR_DEACTIVATION_TYPE("actor roles cannot reactivate this deactivation type"),
    PROVIDER_ADMIN_MULTI_FIRM_TARGET("provider admin cannot act on multi-firm user"),
    TARGET_USER_OUTSIDE_ACTOR_FIRM("target user is not in provider admin's firm"),
    TARGET_PROFILE_OUTSIDE_ACTOR_FIRM("target profile is not in provider admin's firm"),
    TARGET_FIRM_OUTSIDE_ACTOR_FIRM("target firm is not the provider admin's firm"),
    INVALID_REQUEST("request or actor is missing"),
    TARGET_USER_OR_FIRM_MISSING("target user or firm identifier is missing"),
    ROLE_ASSIGNMENT_FACTS_MISSING("role assignment facts or actor are missing"),
    ACTOR_NO_ACTIVE_PROFILE("actor has no active profile with a determinable user type"),
    ACTOR_NOT_EXTERNAL_USER("actor must have an active external profile"),
    ACTOR_NOT_AUTHORISED_TO_CREATE_PROFILE("actor does not have the permission for this profile creation path"),
    ROLE_ASSIGNMENT_NOT_PERMITTED("actor does not hold an assigning role for a requested role"),
    TARGET_PROFILE_NOT_FOUND("target profile does not exist"),
    TARGET_PROFILE_NOT_VISIBLE("actor cannot view the target profile"),
    ACTOR_NO_EXPORT_PERMISSION("actor has no permission to export audit data"),
    EXPORT_SCOPE_NOT_CONSTRAINED("export request is not constrained to a single firm or to INTERNAL users only");

    private final String description;

    PolicyDenialReason(String description) {
        this.description = description;
    }
}
