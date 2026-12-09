package uk.gov.justice.laa.datauserapi.security.opa;

import uk.gov.justice.laa.datauserapi.security.rbac.PolicyDenialReason;

public record OpaLifecycleDecision(boolean allow, Reason reason) {
    public enum Reason {
        ALLOWED,
        INVALID_LIFECYCLE_ACTION,
        ACTOR_MISSING_LIFECYCLE_PERMISSION,
        TARGET_USER_NOT_EXTERNAL,
        LIFECYCLE_IDENTITY_MISSING,
        SELF_TARGET_NOT_ALLOWED,
        LIFECYCLE_FIRM_SCOPE_DENIED,
        TARGET_USER_NOT_DEACTIVATED,
        REACTIVATION_NOT_ALLOWED_FOR_DEACTIVATION_TYPE,
        POLICY_DENIED;

        public PolicyDenialReason denialReason() {
            return switch (this) {
                case ALLOWED -> throw new IllegalStateException("An allowed decision has no denial reason");
                case INVALID_LIFECYCLE_ACTION -> PolicyDenialReason.INVALID_LIFECYCLE_ACTION;
                case ACTOR_MISSING_LIFECYCLE_PERMISSION -> PolicyDenialReason.ACTOR_MISSING_LIFECYCLE_PERMISSION;
                case TARGET_USER_NOT_EXTERNAL -> PolicyDenialReason.TARGET_USER_NOT_EXTERNAL;
                case LIFECYCLE_IDENTITY_MISSING -> PolicyDenialReason.LIFECYCLE_IDENTITY_MISSING;
                case SELF_TARGET_NOT_ALLOWED -> PolicyDenialReason.SELF_TARGET_NOT_ALLOWED;
                case LIFECYCLE_FIRM_SCOPE_DENIED -> PolicyDenialReason.LIFECYCLE_FIRM_SCOPE_DENIED;
                case TARGET_USER_NOT_DEACTIVATED -> PolicyDenialReason.TARGET_USER_NOT_DEACTIVATED;
                case REACTIVATION_NOT_ALLOWED_FOR_DEACTIVATION_TYPE ->
                    PolicyDenialReason.REACTIVATION_NOT_ALLOWED_FOR_DEACTIVATION_TYPE;
                case POLICY_DENIED -> PolicyDenialReason.POLICY_DENIED;
            };
        }
    }
}
