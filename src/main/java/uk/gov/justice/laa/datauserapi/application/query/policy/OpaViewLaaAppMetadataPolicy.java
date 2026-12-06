package uk.gov.justice.laa.datauserapi.application.query.policy;

import java.util.Collection;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.stream.Collectors;

import org.jspecify.annotations.NonNull;
import org.springframework.stereotype.Component;

import uk.gov.justice.laa.datauserapi.application.query.queryappcatalogue.AppCatalogueQuery;
import uk.gov.justice.laa.datauserapi.dto.AuthenticatedAppRole;
import uk.gov.justice.laa.datauserapi.dto.AuthenticatedEntraUser;
import uk.gov.justice.laa.datauserapi.dto.AuthenticatedUserProfile;
import uk.gov.justice.laa.datauserapi.model.Permission;
import uk.gov.justice.laa.datauserapi.security.opa.OpaAuthorizationClient;
import uk.gov.justice.laa.datauserapi.security.rbac.AuthorizationPolicy;
import uk.gov.justice.laa.datauserapi.security.rbac.AuthorizationPolicyFeature;
import uk.gov.justice.laa.datauserapi.security.rbac.OpaReplacement;
import uk.gov.justice.laa.datauserapi.security.rbac.PolicyDecision;
import uk.gov.justice.laa.datauserapi.security.rbac.PolicyDenialReason;

/**
 * Pure role-to-permission authorisation for app-catalogue queries, backed by the same
 * {@code role_permission.rego} table used by {@code /current-user/permissions}. The actor's
 * {@code authzRole}-flagged role names are sent to OPA, which returns the permissions those
 * roles carry; access is granted when {@code VIEW_LAA_APP_METADATA} is among them.
 */
@Component
@OpaReplacement
public class OpaViewLaaAppMetadataPolicy implements AuthorizationPolicy<AppCatalogueQuery> {

    private final OpaAuthorizationClient opaAuthorizationClient;

    public OpaViewLaaAppMetadataPolicy(OpaAuthorizationClient opaAuthorizationClient) {
        this.opaAuthorizationClient = opaAuthorizationClient;
    }

    @Override
    public AuthorizationPolicyFeature feature() {
        return AuthorizationPolicyFeature.OPA;
    }

    @Override
    public @NonNull PolicyDecision evaluate(AppCatalogueQuery query, AuthenticatedEntraUser actor) {
        List<String> roles = roleNames(actor.activeProfile());
        return opaAuthorizationClient.callerPermissions(roles)
                .map(permissions -> permissions.contains(Permission.VIEW_LAA_APP_METADATA.name()))
                .orElse(false)
                ? PolicyDecision.allow()
                : PolicyDecision.deny(PolicyDenialReason.POLICY_DENIED);
    }

    private static List<String> roleNames(AuthenticatedUserProfile profile) {
        return Optional.ofNullable(profile)
                .map(AuthenticatedUserProfile::appRoles)
                .stream()
                .flatMap(Collection::stream)
                .filter(Objects::nonNull)
                .filter(AuthenticatedAppRole::authzRole)
                .map(AuthenticatedAppRole::name)
                .filter(Objects::nonNull)
                .collect(Collectors.toUnmodifiableList());
    }
}
