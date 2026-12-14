package uk.gov.justice.laa.datauserapi.security.rbac;

import java.util.UUID;
import uk.gov.justice.laa.datauserapi.contracts.domain.UserType;
import uk.gov.justice.laa.datauserapi.dto.AuthenticatedEntraUser;
import uk.gov.justice.laa.datauserapi.dto.AuthenticatedUserProfile;
import uk.gov.justice.laa.datauserapi.model.Permission;

/** Evaluates profile visibility without depending on either CQRS side. */
public final class ProfileVisibility {
    private ProfileVisibility() {
    }

    public static boolean isVisible(AuthenticatedEntraUser actor, UUID profileId, UserType userType, UUID firmId) {
        AuthenticatedUserProfile active = actor == null ? null : actor.activeProfile();
        if (active == null || active.userType() == null || profileId == null || userType == null) {
            return false;
        }
        if (active.userType() == UserType.INTERNAL) {
            return userType == UserType.INTERNAL
                    ? ActorPermissions.has(actor, Permission.VIEW_INTERNAL_USER)
                    : ActorPermissions.has(actor, Permission.VIEW_EXTERNAL_USER);
        }
        return active.userType() == UserType.EXTERNAL
                && (profileId.equals(active.id())
                    || (active.firmId() != null && active.firmId().equals(firmId)
                        && ActorPermissions.has(actor, Permission.VIEW_EXTERNAL_USER)));
    }
}
