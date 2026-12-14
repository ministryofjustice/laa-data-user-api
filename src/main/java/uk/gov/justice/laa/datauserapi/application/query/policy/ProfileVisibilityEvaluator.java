package uk.gov.justice.laa.datauserapi.application.query.policy;

import uk.gov.justice.laa.datauserapi.application.query.dto.ProfileVisibilityContext;
import uk.gov.justice.laa.datauserapi.dto.AuthenticatedEntraUser;
import uk.gov.justice.laa.datauserapi.security.rbac.ProfileVisibility;

/**
 * Shared visibility evaluation logic for profile authorization policies.
 * Encapsulates the rules for determining whether an actor may view a specific profile.
 */
public class ProfileVisibilityEvaluator {

    private ProfileVisibilityEvaluator() {
    }

    /**
     * Evaluates whether an actor may view a profile based on the target's visibility context.
     * 
     * Rules:
     * <ul>
     *     <li>internal users viewing internal profiles require VIEW_INTERNAL_USER permission</li>
     *     <li>external users may always view their own profile</li>
     *     <li>external users may view other profiles in their own firm if they have VIEW_EXTERNAL_USER</li>
     *     <li>internal users may view external profiles if they have VIEW_EXTERNAL_USER</li>
     * </ul>
     */
    public static boolean isProfileVisible(AuthenticatedEntraUser actor, ProfileVisibilityContext target) {
        return target != null && ProfileVisibility.isVisible(actor, target.profileId(), target.userType(), target.firmId());
    }
}
