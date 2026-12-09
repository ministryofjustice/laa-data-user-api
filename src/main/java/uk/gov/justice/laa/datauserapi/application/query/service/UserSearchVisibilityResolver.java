package uk.gov.justice.laa.datauserapi.application.query.service;

import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import uk.gov.justice.laa.datauserapi.contracts.dto.UserSearchCriteria;
import uk.gov.justice.laa.datauserapi.security.opa.OpaAuthorizationClient;
import uk.gov.justice.laa.datauserapi.security.opa.OpaAuthorizationProperties;
import uk.gov.justice.laa.datauserapi.security.opa.usersearch.UserSearchVisibilityActor;
import uk.gov.justice.laa.datauserapi.security.opa.usersearch.UserSearchVisibilityFilter;
import uk.gov.justice.laa.datauserapi.security.opa.usersearch.UserSearchJavaVisibilityPolicy;

/**
 * Resolves which {@code EntraUser} rows the actor behind a {@link UserSearchCriteria} may see,
 * using OPA when enabled and the equivalent Java policy otherwise.
 */
@Component
@Transactional(readOnly = true, propagation = Propagation.NOT_SUPPORTED)
public class UserSearchVisibilityResolver {

    private final OpaAuthorizationClient opaAuthorizationClient;
    private final OpaAuthorizationProperties opaAuthorizationProperties;
    private final UserSearchJavaVisibilityPolicy javaVisibilityPolicy;

    public UserSearchVisibilityResolver(OpaAuthorizationClient opaAuthorizationClient,
                                       OpaAuthorizationProperties opaAuthorizationProperties,
                                       UserSearchJavaVisibilityPolicy javaVisibilityPolicy) {
        this.opaAuthorizationClient = opaAuthorizationClient;
        this.opaAuthorizationProperties = opaAuthorizationProperties;
        this.javaVisibilityPolicy = javaVisibilityPolicy;
    }

    public UserSearchVisibilityFilter resolve(UserSearchCriteria criteria) {
        UserSearchVisibilityActor actor = new UserSearchVisibilityActor(
                Boolean.TRUE.equals(criteria.actorInternal()),
                Boolean.TRUE.equals(criteria.actorExternal()),
                Boolean.TRUE.equals(criteria.canViewInternalUsers()),
                Boolean.TRUE.equals(criteria.canViewExternalUsers()),
                criteria.actorFirmId());
        return opaAuthorizationProperties.opaEnabled()
                ? opaAuthorizationClient.userSearchVisibilityFilter(actor)
                : javaVisibilityPolicy.resolve(actor);
    }
}
