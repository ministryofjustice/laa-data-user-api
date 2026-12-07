package uk.gov.justice.laa.datauserapi.application.query.service;

import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import uk.gov.justice.laa.datauserapi.contracts.dto.UserSearchCriteria;
import uk.gov.justice.laa.datauserapi.security.opa.OpaAuthorizationClient;
import uk.gov.justice.laa.datauserapi.security.opa.usersearch.UserSearchVisibilityActor;
import uk.gov.justice.laa.datauserapi.security.opa.usersearch.UserSearchVisibilityFilter;

/**
 * Resolves, via OPA, which {@code EntraUser} rows the actor behind a {@link UserSearchCriteria}
 * may see. This is the sole I/O boundary of the user search row-visibility feature: it talks to
 * OPA and returns a typed decision; translating that decision into a JPA predicate is left to
 * {@link uk.gov.justice.laa.datauserapi.application.query.mapper.UserSearchSpecificationMapper}.
 */
@Component
@Transactional(readOnly = true, propagation = Propagation.NOT_SUPPORTED)
public class UserSearchVisibilityResolver {

    private final OpaAuthorizationClient opaAuthorizationClient;

    public UserSearchVisibilityResolver(OpaAuthorizationClient opaAuthorizationClient) {
        this.opaAuthorizationClient = opaAuthorizationClient;
    }

    public UserSearchVisibilityFilter resolve(UserSearchCriteria criteria) {
        UserSearchVisibilityActor actor = new UserSearchVisibilityActor(
                Boolean.TRUE.equals(criteria.actorInternal()),
                Boolean.TRUE.equals(criteria.actorExternal()),
                Boolean.TRUE.equals(criteria.canViewInternalUsers()),
                Boolean.TRUE.equals(criteria.canViewExternalUsers()),
                criteria.actorFirmId());
        return opaAuthorizationClient.userSearchVisibilityFilter(actor);
    }
}
