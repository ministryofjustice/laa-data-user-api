package uk.gov.justice.laa.datauserapi.application.query.policy;

import java.util.UUID;

import org.springframework.stereotype.Component;

import uk.gov.justice.laa.datauserapi.application.query.dto.ProfileVisibilityContext;
import uk.gov.justice.laa.datauserapi.contracts.domain.UserType;
import uk.gov.justice.laa.datauserapi.dto.AuthenticatedEntraUser;

/**
 * Decides whether an actor may see deleted-user audit records. Deletion snapshots do not record the user type and
 * only non-internal users can be deleted through this API, so every record is treated as an EXTERNAL profile and
 * visibility follows {@link CanViewProfilePolicy}. Fails closed for a missing actor.
 */
@Component
public class DeletedUserRecordVisibility {

    // Profile visibility fails closed on a null profile id. A deleted user has no live profile, so use an id that can
    // never match an actor's own profile; external actors are therefore never granted the "own profile" rule.
    private static final ProfileVisibilityContext DELETED_USER_AS_EXTERNAL_PROFILE =
            new ProfileVisibilityContext(true, UUID.randomUUID(), UserType.EXTERNAL, null);

    private final CanViewProfilePolicy profilePolicy;

    public DeletedUserRecordVisibility(CanViewProfilePolicy profilePolicy) {
        this.profilePolicy = profilePolicy;
    }

    public boolean canViewDeletedRecords(AuthenticatedEntraUser actor) {
        return actor != null && profilePolicy.evaluate(DELETED_USER_AS_EXTERNAL_PROFILE, actor).granted();
    }
}
