package uk.gov.justice.laa.datauserapi.application.command.policy;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import uk.gov.justice.laa.datauserapi.application.command.dto.RoleManagementAuthorizationContext;
import uk.gov.justice.laa.datauserapi.contracts.domain.UserType;
import uk.gov.justice.laa.datauserapi.dto.AuthenticatedEntraUser;
import uk.gov.justice.laa.datauserapi.dto.AuthenticatedUserProfile;
import uk.gov.justice.laa.datauserapi.security.rbac.InvalidAuthorizationConfigurationException;

class RoleManagementPermissionPolicyTest {
    private final RoleManagementPermissionPolicy policy = new RoleManagementPermissionPolicy();

    @Test
    void missingInactiveOrUntypedActiveProfileFailsClosedForNoOp() {
        UUID firm = UUID.randomUUID();
        var context = new RoleManagementAuthorizationContext(true, UUID.randomUUID(), UserType.EXTERNAL, firm, Set.of(), false);
        var missing = AuthenticatedEntraUser.builder().build();
        var inactive = actor(false, UserType.EXTERNAL, firm);
        var untyped = actor(true, null, firm);

        assertThat(policy.evaluate(context, null).granted()).isFalse();
        assertThat(policy.evaluate(context, missing).granted()).isFalse();
        assertThat(policy.evaluate(context, inactive).granted()).isFalse();
        assertThat(policy.evaluate(context, untyped).granted()).isFalse();
    }

    @Test
    void missingOrDifferentFirmFailsClosedForExternalActor() {
        UUID firm = UUID.randomUUID();
        var actor = actor(true, UserType.EXTERNAL, firm);

        assertThat(policy.evaluate(new RoleManagementAuthorizationContext(true, UUID.randomUUID(), UserType.EXTERNAL,
                null, Set.of(), false), actor).granted())
                .isFalse();
        assertThat(policy.evaluate(new RoleManagementAuthorizationContext(true, UUID.randomUUID(), UserType.EXTERNAL,
                UUID.randomUUID(), Set.of(), false), actor)
                .granted()).isFalse();
        assertThat(policy.evaluate(new RoleManagementAuthorizationContext(true, UUID.randomUUID(), UserType.EXTERNAL,
                firm, Set.of(), false),
                actor(true, UserType.EXTERNAL, null)).granted()).isFalse();
        assertThat(policy.evaluate(new RoleManagementAuthorizationContext(true, UUID.randomUUID(), UserType.EXTERNAL,
                firm, Set.of(), false), actor).granted())
                .isTrue();
    }

    @Test
    void missingTargetTypeCannotBeTreatedAsExternal() {
        assertThatThrownBy(() -> policy.requiredPermissionsForIds(null, Set.of(), Set.of(UUID.randomUUID())))
                .isInstanceOf(InvalidAuthorizationConfigurationException.class);
    }

    private AuthenticatedEntraUser actor(boolean active, UserType type, UUID firm) {
        return AuthenticatedEntraUser.builder()
                .activeProfile(AuthenticatedUserProfile.builder().activeProfile(active).userType(type)
                        .firmId(firm).build()).build();
    }
}
