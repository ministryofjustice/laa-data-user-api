package uk.gov.justice.laa.datauserapi.application.query.policy;

import org.junit.jupiter.api.Test;
import uk.gov.justice.laa.datauserapi.contracts.domain.UserType;
import uk.gov.justice.laa.datauserapi.dto.AuthenticatedAppRole;
import uk.gov.justice.laa.datauserapi.dto.AuthenticatedEntraUser;
import uk.gov.justice.laa.datauserapi.dto.AuthenticatedUserProfile;
import uk.gov.justice.laa.datauserapi.model.Permission;

import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

class DeletedUserRecordVisibilityTest {

    private final DeletedUserRecordVisibility visibility = new DeletedUserRecordVisibility(new CanViewProfilePolicy());

    @Test
    void internalActorWithViewExternalUserMayViewDeletedRecords() {
        assertThat(visibility.canViewDeletedRecords(actor(UserType.INTERNAL, Permission.VIEW_EXTERNAL_USER))).isTrue();
    }

    @Test
    void internalActorWithOnlyViewInternalUserMayNotViewDeletedRecords() {
        assertThat(visibility.canViewDeletedRecords(actor(UserType.INTERNAL, Permission.VIEW_INTERNAL_USER))).isFalse();
    }

    @Test
    void externalActorMayNotViewDeletedRecords() {
        assertThat(visibility.canViewDeletedRecords(actor(UserType.EXTERNAL, Permission.VIEW_EXTERNAL_USER))).isFalse();
    }

    @Test
    void missingActorMayNotViewDeletedRecords() {
        assertThat(visibility.canViewDeletedRecords(null)).isFalse();
    }

    private static AuthenticatedEntraUser actor(UserType userType, Permission... permissions) {
        AuthenticatedAppRole role = new AuthenticatedAppRole(UUID.randomUUID(), "Role", 1, "ROLE", false,
                null, null, "Role", true, null, Set.of(permissions));
        AuthenticatedUserProfile profile = AuthenticatedUserProfile.builder()
                .id(UUID.randomUUID())
                .activeProfile(true)
                .userType(userType)
                .firmId(userType == UserType.EXTERNAL ? UUID.randomUUID() : null)
                .appRoles(Set.of(role))
                .build();
        return AuthenticatedEntraUser.builder().entraOid("actor").active(true).activeProfile(profile).build();
    }
}
