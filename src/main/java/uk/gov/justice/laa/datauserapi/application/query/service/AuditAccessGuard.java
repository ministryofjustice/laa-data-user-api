package uk.gov.justice.laa.datauserapi.application.query.service;

import org.springframework.security.authorization.AuthorizationDeniedException;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;
import uk.gov.justice.laa.datauserapi.application.query.dto.AuditAccountRow;
import uk.gov.justice.laa.datauserapi.application.query.dto.AuditProfileRow;
import uk.gov.justice.laa.datauserapi.application.query.dto.AuditVisibleProfiles;
import uk.gov.justice.laa.datauserapi.application.query.dto.ProfileVisibilityContext;
import uk.gov.justice.laa.datauserapi.application.query.mapper.UserAccountVisibilityContextFactory;
import uk.gov.justice.laa.datauserapi.application.query.policy.CanViewAuditUserPolicy;
import uk.gov.justice.laa.datauserapi.application.query.policy.CanViewProfilePolicy;
import uk.gov.justice.laa.datauserapi.dto.AuthenticatedEntraUser;
import uk.gov.justice.laa.datauserapi.security.rbac.PolicyAuthorizationDenial;
import uk.gov.justice.laa.datauserapi.security.rbac.PolicyDecision;

import java.util.Comparator;
import java.util.List;

/**
 * Applies the visibility rules to the rows read for an audit user detail: the account must be visible to the actor,
 * and only visible profiles are counted and returned, at most {@value #MAX_PROFILES} of them.
 */
@Component
@Transactional(readOnly = true)
public class AuditAccessGuard {

    static final int MAX_PROFILES = 100;

    // Active profile first, then by id, so the profiles kept under MAX_PROFILES are stable between calls.
    private static final Comparator<AuditProfileRow> PROFILE_ORDER = Comparator
            .comparing(AuditProfileRow::activeProfile, Comparator.reverseOrder())
            .thenComparing(AuditProfileRow::id);

    private final CanViewAuditUserPolicy accountPolicy;
    private final CanViewProfilePolicy profilePolicy;
    private final UserAccountVisibilityContextFactory contextFactory;

    public AuditAccessGuard(CanViewAuditUserPolicy accountPolicy, CanViewProfilePolicy profilePolicy,
                            UserAccountVisibilityContextFactory contextFactory) {
        this.accountPolicy = accountPolicy;
        this.profilePolicy = profilePolicy;
        this.contextFactory = contextFactory;
    }

    /**
     * Repeats the account-visibility check against the rows used for the response, because the handler-level check
     * read the account in a separate transaction.
     */
    public void requireAccountVisible(AuditAccountRow account, List<AuditProfileRow> profileRows,
                                      AuthenticatedEntraUser actor) {
        PolicyDecision decision = accountPolicy.evaluate(
                contextFactory.fromFacts(account.entraOid(), account.multiFirmUser(), profileRows), actor);
        if (!decision.granted()) {
            throw new AuthorizationDeniedException("Access denied", new PolicyAuthorizationDenial(decision.reason()));
        }
    }

    public AuditVisibleProfiles selectVisibleProfiles(List<AuditProfileRow> profileRows, AuthenticatedEntraUser actor) {
        List<AuditProfileRow> visible = profileRows.stream()
                .filter(profile -> canViewProfile(profile, actor))
                .sorted(PROFILE_ORDER)
                .toList();
        return new AuditVisibleProfiles(visible.stream().limit(MAX_PROFILES).toList(), visible.size());
    }

    private boolean canViewProfile(AuditProfileRow profile, AuthenticatedEntraUser actor) {
        ProfileVisibilityContext context = new ProfileVisibilityContext(
                true, profile.id(), profile.userType(), profile.firmId());
        return profilePolicy.evaluate(context, actor).granted();
    }
}
