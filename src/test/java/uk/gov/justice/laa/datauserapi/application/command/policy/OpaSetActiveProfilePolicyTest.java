package uk.gov.justice.laa.datauserapi.application.command.policy;

import org.junit.jupiter.api.Test;
import uk.gov.justice.laa.datauserapi.application.command.dto.SetActiveProfileContext;
import uk.gov.justice.laa.datauserapi.contracts.domain.UserType;
import uk.gov.justice.laa.datauserapi.dto.AuthenticatedEntraUser;
import uk.gov.justice.laa.datauserapi.dto.AuthenticatedUserProfile;
import uk.gov.justice.laa.datauserapi.security.opa.OpaAuthorizationClient;
import uk.gov.justice.laa.datauserapi.security.opa.setactiveprofile.SetActiveProfileOpaInput;

import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class OpaSetActiveProfilePolicyTest {

    private final OpaAuthorizationClient opaAuthorizationClient = mock(OpaAuthorizationClient.class);
    private final OpaSetActiveProfilePolicy policy = new OpaSetActiveProfilePolicy(opaAuthorizationClient);

    @Test
    void sendsActorAndTargetAttributesToOpaAndGrantsWhenAllowed() {
        UUID ownerId = UUID.randomUUID();
        UUID profileId = UUID.randomUUID();
        SetActiveProfileContext context =
                new SetActiveProfileContext(true, profileId, ownerId, true, UserType.EXTERNAL);
        AuthenticatedUserProfile activeExternalProfile = AuthenticatedUserProfile.builder()
                .id(UUID.randomUUID()).activeProfile(true).userType(UserType.EXTERNAL).build();
        AuthenticatedUserProfile requestedProfile = AuthenticatedUserProfile.builder()
                .id(profileId).userType(UserType.EXTERNAL).build();
        AuthenticatedEntraUser actor = AuthenticatedEntraUser.builder()
                .id(ownerId)
                .activeProfile(activeExternalProfile)
                .multiFirmUser(true)
                .userProfiles(Set.of(activeExternalProfile, requestedProfile))
                .build();
        when(opaAuthorizationClient.setActiveProfileAllowed(any())).thenReturn(true);

        assertThat(policy.evaluate(context, actor).granted()).isTrue();

        verify(opaAuthorizationClient).setActiveProfileAllowed(new SetActiveProfileOpaInput(
                new SetActiveProfileOpaInput.Actor("EXTERNAL", true, true),
                new SetActiveProfileOpaInput.Target(true, true, true, "EXTERNAL")));
    }

    @Test
    void deniesWhenOpaDeniesTheDecision() {
        SetActiveProfileContext context = SetActiveProfileContext.missing();
        AuthenticatedEntraUser actor = AuthenticatedEntraUser.builder().id(UUID.randomUUID()).build();
        when(opaAuthorizationClient.setActiveProfileAllowed(any())).thenReturn(false);

        assertThat(policy.evaluate(context, actor).granted()).isFalse();
    }

    @Test
    void evaluateCurrentStateUsesSuppliedActiveExternalProfileFlagRatherThanTokenClaim() {
        UUID ownerId = UUID.randomUUID();
        UUID profileId = UUID.randomUUID();
        SetActiveProfileContext context =
                new SetActiveProfileContext(true, profileId, ownerId, true, UserType.EXTERNAL);
        AuthenticatedUserProfile requestedProfile = AuthenticatedUserProfile.builder()
                .id(profileId).userType(UserType.EXTERNAL).build();
        AuthenticatedEntraUser actor = AuthenticatedEntraUser.builder()
                .id(ownerId)
                .activeProfile(null)
                .userProfiles(Set.of(requestedProfile))
                .build();
        when(opaAuthorizationClient.setActiveProfileAllowed(any())).thenReturn(true);

        assertThat(policy.evaluateCurrentState(context, actor, true, true).granted()).isTrue();

        verify(opaAuthorizationClient).setActiveProfileAllowed(new SetActiveProfileOpaInput(
                new SetActiveProfileOpaInput.Actor(null, true, true),
                new SetActiveProfileOpaInput.Target(true, true, true, "EXTERNAL")));
    }
}
