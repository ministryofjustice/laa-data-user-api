package uk.gov.justice.laa.datauserapi.application.query.policy;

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

    private static final ProfileVisibilityContext DELETED_USER_AS_EXTERNAL_PROFILE =
            new ProfileVisibilityContext(true, null, UserType.EXTERNAL, null);

    private final CanViewProfilePolicy profilePolicy;

    public DeletedUserRecordVisibility(CanViewProfilePolicy profilePolicy) {
        this.profilePolicy = profilePolicy;
    }

    public boolean canViewDeletedRecords(AuthenticatedEntraUser actor) {
        return actor != null && profilePolicy.evaluate(DELETED_USER_AS_EXTERNAL_PROFILE, actor).granted();
    }
}
