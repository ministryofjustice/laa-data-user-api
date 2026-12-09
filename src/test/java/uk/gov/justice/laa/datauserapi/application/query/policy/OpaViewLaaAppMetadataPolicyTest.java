package uk.gov.justice.laa.datauserapi.application.query.policy;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

import org.junit.jupiter.api.Test;

import uk.gov.justice.laa.datauserapi.application.query.queryappcatalogue.GetAppsQuery;
import uk.gov.justice.laa.datauserapi.contracts.domain.UserType;
import uk.gov.justice.laa.datauserapi.dto.AuthenticatedAppRole;
import uk.gov.justice.laa.datauserapi.dto.AuthenticatedEntraUser;
import uk.gov.justice.laa.datauserapi.dto.AuthenticatedUserProfile;
import uk.gov.justice.laa.datauserapi.model.AuthzRole;
import uk.gov.justice.laa.datauserapi.model.Permission;
import uk.gov.justice.laa.datauserapi.security.opa.OpaAuthorizationClient;
import uk.gov.justice.laa.datauserapi.security.rbac.AuthorizationPolicyFeature;

class OpaViewLaaAppMetadataPolicyTest {

    private final OpaAuthorizationClient opaAuthorizationClient = mock(OpaAuthorizationClient.class);
    private final OpaViewLaaAppMetadataPolicy policy = new OpaViewLaaAppMetadataPolicy(opaAuthorizationClient);

    @Test
    void isAnOpaFeaturePolicy() {
        assertThat(policy.feature()).isEqualTo(AuthorizationPolicyFeature.OPA);
    }

    @Test
    void sendsOnlyAuthzRoleFlaggedRoleNamesAndGrantsWhenOpaReturnsThePermission() {
        AuthenticatedAppRole authzRole = new AuthenticatedAppRole(
                UUID.randomUUID(), AuthzRole.INTERNAL_USER_VIEWER.getRoleName(), 0, null,
                false, null, null, null, true, null, Set.of());
        AuthenticatedAppRole nonAuthzRole = new AuthenticatedAppRole(
                UUID.randomUUID(), "Display-only role", 1, null,
                false, null, null, null, false, null, Set.of());
        AuthenticatedEntraUser actor = AuthenticatedEntraUser.builder()
                .entraOid(UUID.randomUUID().toString())
                .activeProfile(AuthenticatedUserProfile.builder()
                        .userType(UserType.INTERNAL)
                        .appRoles(Set.of(authzRole, nonAuthzRole))
                        .build())
                .build();
        when(opaAuthorizationClient.callerPermissions(List.of(AuthzRole.INTERNAL_USER_VIEWER.getRoleName())))
                .thenReturn(Optional.of(List.of(Permission.VIEW_LAA_APP_METADATA.name())));

        assertThat(policy.evaluate(new GetAppsQuery(), actor).granted()).isTrue();

        verify(opaAuthorizationClient).callerPermissions(List.of(AuthzRole.INTERNAL_USER_VIEWER.getRoleName()));
    }

    @Test
    void deniesWhenOpaDoesNotReturnThePermission() {
        AuthenticatedEntraUser actor = AuthenticatedEntraUser.builder()
                .entraOid(UUID.randomUUID().toString())
                .activeProfile(AuthenticatedUserProfile.builder()
                        .userType(UserType.INTERNAL)
                        .appRoles(Set.of())
                        .build())
                .build();
        when(opaAuthorizationClient.callerPermissions(List.of())).thenReturn(Optional.of(List.of()));

        assertThat(policy.evaluate(new GetAppsQuery(), actor).granted()).isFalse();
    }

    @Test
    void deniesWhenOpaReturnsNoPermissionsAtAll() {
        AuthenticatedEntraUser actor = AuthenticatedEntraUser.builder()
                .entraOid(UUID.randomUUID().toString())
                .activeProfile(AuthenticatedUserProfile.builder()
                        .userType(UserType.INTERNAL)
                        .appRoles(Set.of())
                        .build())
                .build();
        when(opaAuthorizationClient.callerPermissions(List.of())).thenReturn(Optional.empty());

        assertThat(policy.evaluate(new GetAppsQuery(), actor).granted()).isFalse();
    }

    @Test
    void deniesWhenActorHasNoActiveProfile() {
        AuthenticatedEntraUser actor = AuthenticatedEntraUser.builder()
                .entraOid(UUID.randomUUID().toString())
                .build();
        when(opaAuthorizationClient.callerPermissions(List.of())).thenReturn(Optional.of(List.of()));

        assertThat(policy.evaluate(new GetAppsQuery(), actor).granted()).isFalse();
    }
}
