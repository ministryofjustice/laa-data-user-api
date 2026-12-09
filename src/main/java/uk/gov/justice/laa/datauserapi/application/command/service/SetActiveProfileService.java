package uk.gov.justice.laa.datauserapi.application.command.service;

import org.springframework.security.authorization.AuthorizationDeniedException;
import org.springframework.stereotype.Service;
import uk.gov.justice.laa.datauserapi.application.command.dto.SetActiveProfileContext;
import uk.gov.justice.laa.datauserapi.application.command.dto.SetActiveProfileFacts;
import uk.gov.justice.laa.datauserapi.application.command.policy.OpaSetActiveProfilePolicy;
import uk.gov.justice.laa.datauserapi.application.command.policy.SetActiveProfilePolicy;
import uk.gov.justice.laa.datauserapi.application.command.userprofile.SetActiveProfileCommand;
import uk.gov.justice.laa.datauserapi.contracts.response.CommandResult;
import uk.gov.justice.laa.datauserapi.dto.AuthenticatedEntraUser;
import uk.gov.justice.laa.datauserapi.security.opa.trial.ProfileTrialConfiguration;
import uk.gov.justice.laa.datauserapi.security.rbac.PolicyAuthorizationDenial;
import uk.gov.justice.laa.datauserapi.security.rbac.PolicyDecision;

/**
 * Orchestrates the active-profile switch across three phases that each run with their own,
 * separately-scoped transaction so that the authorization recheck (including a possible OPA
 * network call) never runs while a database transaction or row lock is held:
 * <ol>
 *   <li>{@link SetActiveProfileFactsLoader} reads the current facts without locking anything;</li>
 *   <li>both engines are rechecked against those facts with no transaction open at all;</li>
 *   <li>{@link SetActiveProfileWriteService} re-acquires the row locks, re-reads the same facts,
 *       and only applies the write if they still match what was authorized.</li>
 * </ol>
 */
@Service
public class SetActiveProfileService {

    private final SetActiveProfileFactsLoader factsLoader;
    private final SetActiveProfileWriteService writeService;
    private final SetActiveProfilePolicy legacyPolicy;
    private final OpaSetActiveProfilePolicy opaPolicy;
    private final ProfileTrialConfiguration.Engines engines;

    public SetActiveProfileService(
            SetActiveProfileFactsLoader factsLoader,
            SetActiveProfileWriteService writeService,
            SetActiveProfilePolicy legacyPolicy,
            OpaSetActiveProfilePolicy opaPolicy,
            ProfileTrialConfiguration.Engines engines) {
        this.factsLoader = factsLoader;
        this.writeService = writeService;
        this.legacyPolicy = legacyPolicy;
        this.opaPolicy = opaPolicy;
        this.engines = engines;
    }

    public CommandResult setActiveProfile(SetActiveProfileCommand command, AuthenticatedEntraUser actor) {
        SetActiveProfileFacts facts = factsLoader.load(command);
        PolicyDecision decision =
                evaluateEngines(facts.context(), actor, facts.activeExternal(), facts.multiFirmUser());
        if (!decision.granted()) {
            throw new AuthorizationDeniedException("Active profile selection denied",
                    new PolicyAuthorizationDenial(decision.reason()));
        }
        return writeService.apply(command, actor, facts);
    }

    /**
     * Evaluates the actor's and target profile's attributes against the freshly read state,
     * mirroring the engine selection used by the entry-point {@code @PolicyGuarded} evaluation: both
     * engines run when both are enabled, and disabling legacy policies only takes effect while OPA
     * is enabled.
     */
    private PolicyDecision evaluateEngines(SetActiveProfileContext context, AuthenticatedEntraUser actor,
            boolean activeExternal, boolean multiFirmUser) {
        boolean legacyEnabled = engines.legacyPoliciesEnabled() || !engines.opaEnabled();
        if (legacyEnabled) {
            PolicyDecision legacyDecision =
                    legacyPolicy.evaluateCurrentState(context, actor, activeExternal, multiFirmUser);
            if (!legacyDecision.granted()) {
                return legacyDecision;
            }
        }
        return engines.opaEnabled()
                ? opaPolicy.evaluateCurrentState(context, actor, activeExternal, multiFirmUser)
                : PolicyDecision.allow();
    }
}
