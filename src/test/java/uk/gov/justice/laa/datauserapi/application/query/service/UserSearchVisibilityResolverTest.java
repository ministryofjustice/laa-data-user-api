package uk.gov.justice.laa.datauserapi.application.query.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import java.util.UUID;

import org.junit.jupiter.api.Test;
import uk.gov.justice.laa.datauserapi.contracts.dto.UserSearchCriteria;
import uk.gov.justice.laa.datauserapi.security.opa.OpaAuthorizationClient;
import uk.gov.justice.laa.datauserapi.security.opa.OpaAuthorizationProperties;
import uk.gov.justice.laa.datauserapi.security.opa.usersearch.UserSearchJavaVisibilityPolicy;
import uk.gov.justice.laa.datauserapi.security.opa.usersearch.UserSearchVisibilityFilter;

class UserSearchVisibilityResolverTest {

    private final OpaAuthorizationClient opaAuthorizationClient = mock(OpaAuthorizationClient.class);
    private final UserSearchJavaVisibilityPolicy javaVisibilityPolicy = new UserSearchJavaVisibilityPolicy();

    @Test
    void usesJavaVisibilityPolicyWhenOpaIsDisabled() {
        UUID firmId = UUID.randomUUID();
        UserSearchCriteria criteria = mock(UserSearchCriteria.class);
        when(criteria.actorExternal()).thenReturn(true);
        when(criteria.actorFirmId()).thenReturn(firmId);
        when(criteria.canViewExternalUsers()).thenReturn(true);
        UserSearchVisibilityResolver resolver = new UserSearchVisibilityResolver(
                opaAuthorizationClient, new OpaAuthorizationProperties(false), javaVisibilityPolicy);

        UserSearchVisibilityFilter result = resolver.resolve(criteria);

        assertThat(result).isInstanceOf(UserSearchVisibilityFilter.Conditional.class);
        verifyNoInteractions(opaAuthorizationClient);
    }

    @Test
    void usesOpaWhenEnabled() {
        UserSearchCriteria criteria = mock(UserSearchCriteria.class);
        UserSearchVisibilityFilter expected = new UserSearchVisibilityFilter.AllowAll();
        when(opaAuthorizationClient.userSearchVisibilityFilter(org.mockito.ArgumentMatchers.any()))
                .thenReturn(expected);
        UserSearchVisibilityResolver resolver = new UserSearchVisibilityResolver(
                opaAuthorizationClient, new OpaAuthorizationProperties(true), javaVisibilityPolicy);

        assertThat(resolver.resolve(criteria)).isSameAs(expected);

        verify(opaAuthorizationClient).userSearchVisibilityFilter(org.mockito.ArgumentMatchers.any());
    }
}
