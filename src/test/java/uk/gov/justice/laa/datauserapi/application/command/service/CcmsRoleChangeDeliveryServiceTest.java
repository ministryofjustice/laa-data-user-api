package uk.gov.justice.laa.datauserapi.application.command.service;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.mockito.ArgumentCaptor;
import org.springframework.retry.support.RetryTemplate;
import uk.gov.justice.laa.datauserapi.application.command.dto.CcmsRoleChangeRequest;
import uk.gov.justice.laa.datauserapi.application.command.dto.CcmsRoleChangeSnapshot;
import uk.gov.justice.laa.datauserapi.application.command.dto.CcmsSyncProfile;
import uk.gov.justice.laa.datauserapi.contracts.domain.UserType;
import uk.gov.justice.laa.datauserapi.exception.CcmsSyncException;
import uk.gov.justice.laa.datauserapi.application.command.registry.SqsClientRegistry;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.verifyNoMoreInteractions;
import static org.mockito.Mockito.when;

class CcmsRoleChangeDeliveryServiceTest {
    private static final String ACTOR_OID = "actor-oid";
    private static final LocalDateTime MUTATION_VERSION = LocalDateTime.of(2026, 1, 2, 3, 4, 5);
    private static final LocalDateTime DELIVERY_TIMESTAMP = LocalDateTime.of(2026, 1, 2, 3, 4, 5);

    private final CcmsRoleChangePersistenceService persistence = mock(CcmsRoleChangePersistenceService.class);
    private final CcmsSyncSender sender = mock(CcmsSyncSender.class);
    private final SqsClientRegistry queues = mock(SqsClientRegistry.class);
    private final Clock clock = Clock.fixed(Instant.parse("2026-01-02T03:04:05Z"), ZoneOffset.UTC);
    private final CcmsRoleChangeDeliveryService service = new CcmsRoleChangeDeliveryService(
            persistence, sender,
            RetryTemplate.builder().maxAttempts(3).noBackoff().retryOn(CcmsSyncException.class).build(), clock, queues);
    private final UUID profileId = UUID.randomUUID();
    private final UUID appId = UUID.randomUUID();
    private final CcmsSyncProfile profile = new CcmsSyncProfile(profileId, "user-oid", UUID.randomUUID(),
            "First", "Last", "user@example.test", UserType.INTERNAL, null, Map.of());

    @BeforeEach
    void configureDistinctQueues() {
        when(queues.getSqsQueueUrl(any(String.class)))
                .thenAnswer(invocation -> Optional.of("queue/" + invocation.getArgument(0, String.class)));
    }

    @Test
    void sendsOneUnionForChangedApplicationsAndUnchangedApplicationSharingQueue() {
        String first = "ccms";
        String second = "ebs";
        String unchanged = "civil-apply";
        String unrelated = "other-queue-app";
        when(queues.getSqsQueueUrl(first)).thenReturn(Optional.of("shared-queue"));
        when(queues.getSqsQueueUrl(second)).thenReturn(Optional.of("shared-queue"));
        when(queues.getSqsQueueUrl(unchanged)).thenReturn(Optional.of("shared-queue"));
        var current = new CcmsSyncProfile(profileId, "user-oid", UUID.randomUUID(),
                "First", "Last", "user@example.test", UserType.INTERNAL, null,
                Map.of(first, Set.of("ccms-role", "shared-role"), second, Set.of("ebs-role", "shared-role"),
                        unchanged, Set.of("apply-role"), unrelated, Set.of("unrelated-role")));
        var request = request(Set.of(appId, UUID.randomUUID()), true);
        when(persistence.load(request)).thenReturn(Optional.of(new CcmsRoleChangeSnapshot(current,
                Map.of(first, current.rolesByApplication().get(first), second, current.rolesByApplication().get(second)))));
        when(persistence.markSuccessful(request, ACTOR_OID)).thenReturn(true);

        service.deliver(request, ACTOR_OID);

        var appOid = ArgumentCaptor.forClass(String.class);
        verify(sender).sendRoleChangeMessage(eq(current), appOid.capture(),
                eq(Set.of("ccms-role", "ebs-role", "shared-role", "apply-role")),
                eq(DELIVERY_TIMESTAMP), any(UUID.class));
        assertThat(appOid.getValue()).isIn(first, second);
        verifyNoMoreInteractions(sender);
        verify(persistence).markSuccessful(request, ACTOR_OID);
    }

    @Test
    void finalRoleRemovalPreservesUnchangedRolesOnSameQueue() {
        when(queues.getSqsQueueUrl("removed-app")).thenReturn(Optional.of("shared-queue"));
        when(queues.getSqsQueueUrl("unchanged-app")).thenReturn(Optional.of("shared-queue"));
        var current = new CcmsSyncProfile(profileId, "user-oid", UUID.randomUUID(),
                "First", "Last", "user@example.test", UserType.INTERNAL, null,
                Map.of("unchanged-app", Set.of("retained-role")));
        var request = request(Set.of(appId), true);
        when(persistence.load(request)).thenReturn(Optional.of(new CcmsRoleChangeSnapshot(current,
                Map.of("removed-app", Set.of()))));
        when(persistence.markSuccessful(request, ACTOR_OID)).thenReturn(true);

        service.deliver(request, ACTOR_OID);

        verify(sender).sendRoleChangeMessage(eq(current), eq("removed-app"), eq(Set.of("retained-role")),
                eq(DELIVERY_TIMESTAMP), any(UUID.class));
        verifyNoMoreInteractions(sender);
    }

    @Test
    void sendsSingleEmptySetWhenAllApplicationsOnQueueLoseFinalRoles() {
        when(queues.getSqsQueueUrl("first-app")).thenReturn(Optional.of("shared-queue"));
        when(queues.getSqsQueueUrl("second-app")).thenReturn(Optional.of("shared-queue"));
        var request = request(Set.of(appId, UUID.randomUUID()), true);
        when(persistence.load(request)).thenReturn(Optional.of(snapshot(
                Map.of("first-app", Set.of(), "second-app", Set.of()))));
        when(persistence.markSuccessful(request, ACTOR_OID)).thenReturn(true);

        service.deliver(request, ACTOR_OID);

        verify(sender).sendRoleChangeMessage(eq(profile), any(String.class), eq(Set.of()),
                eq(DELIVERY_TIMESTAMP), any(UUID.class));
        verifyNoMoreInteractions(sender);
        verify(persistence).markSuccessful(request, ACTOR_OID);
    }

    @Test
    void unavailableChangedQueueCannotMarkProfileSuccessful() {
        when(queues.getSqsQueueUrl(appId.toString())).thenReturn(Optional.empty());
        var request = request(Set.of(appId), true);
        when(persistence.load(request)).thenReturn(Optional.of(snapshot(Map.of(appId.toString(), Set.of()))));

        service.deliver(request, ACTOR_OID);

        verifyNoInteractions(sender);
        verify(persistence, never()).markSuccessful(any(CcmsRoleChangeRequest.class), any(String.class));
    }

    @ParameterizedTest
    @MethodSource("unavailableQueueUrls")
    void unavailableChangedQueueDoesNotPreventDeliveryToConfiguredQueue(Optional<String> unavailableQueue) {
        String unavailableApp = "unavailable-app";
        String availableApp = "available-app";
        when(queues.getSqsQueueUrl(unavailableApp)).thenReturn(unavailableQueue);
        var request = request(Set.of(appId, UUID.randomUUID()), true);
        when(persistence.load(request)).thenReturn(Optional.of(snapshot(
                Map.of(unavailableApp, Set.of("unavailable-role"), availableApp, Set.of("available-role")))));

        service.deliver(request, ACTOR_OID);

        verify(sender).sendRoleChangeMessage(eq(profile), eq(availableApp), eq(Set.of("available-role")),
                eq(DELIVERY_TIMESTAMP), any(UUID.class));
        verifyNoMoreInteractions(sender);
        verify(persistence, never()).markSuccessful(any(CcmsRoleChangeRequest.class), any(String.class));
    }

    private static java.util.stream.Stream<Optional<String>> unavailableQueueUrls() {
        return java.util.stream.Stream.of(Optional.empty(), Optional.of(""), Optional.of("  "), Optional.of("NONE"));
    }

    @Test
    void deliversEmptyRoleSetForRequestedApplicationAndMarksPreviouslySynchronisedProfileSuccessful() {
        var request = request(Set.of(appId), true);
        var rolesByApplication = Map.of(appId.toString(), Set.<String>of());
        when(persistence.load(request)).thenReturn(Optional.of(snapshot(rolesByApplication)));
        when(persistence.markSuccessful(request, ACTOR_OID)).thenReturn(true);

        service.deliver(request, ACTOR_OID);

        verify(sender).sendRoleChangeMessage(eq(profile), eq(appId.toString()), eq(Set.of()),
                eq(DELIVERY_TIMESTAMP), any(UUID.class));
        verify(persistence).markSuccessful(request, ACTOR_OID);
    }

    @Test
    void retriesWithSameNotificationIdForAnApplication() {
        var request = request(Set.of(appId), true);
        var roles = Set.of("role-one");
        when(persistence.load(request)).thenReturn(Optional.of(snapshot(Map.of(appId.toString(), roles))));
        when(persistence.markSuccessful(request, ACTOR_OID)).thenReturn(true);
        doThrow(new CcmsSyncException(CcmsSyncException.Reason.DOWNSTREAM_TIMEOUT)).doNothing()
                .when(sender).sendRoleChangeMessage(any(CcmsSyncProfile.class), any(String.class), any(),
                        any(LocalDateTime.class), any(UUID.class));

        service.deliver(request, ACTOR_OID);

        var notificationIds = ArgumentCaptor.forClass(UUID.class);
        verify(sender, times(2)).sendRoleChangeMessage(
                eq(profile), eq(appId.toString()), eq(roles), eq(DELIVERY_TIMESTAMP),
                notificationIds.capture());
        assertThat(notificationIds.getAllValues()).hasSize(2).containsOnly(notificationIds.getValue());
        verify(persistence).markSuccessful(request, ACTOR_OID);
    }

    @Test
    void continuesOtherApplicationsAndDoesNotMarkSuccessWhenAnyDeliveryFails() {
        var request = request(Set.of(appId), true);
        var otherAppId = UUID.randomUUID().toString();
        var rolesByApplication = new LinkedHashMap<String, Set<String>>();
        rolesByApplication.put(appId.toString(), Set.of("role-one"));
        rolesByApplication.put(otherAppId, Set.of("role-two"));
        when(persistence.load(request)).thenReturn(Optional.of(snapshot(rolesByApplication)));
        doThrow(new CcmsSyncException(CcmsSyncException.Reason.DOWNSTREAM_UNAVAILABLE))
                .when(sender).sendRoleChangeMessage(eq(profile), eq(appId.toString()), eq(Set.of("role-one")),
                        eq(DELIVERY_TIMESTAMP), any(UUID.class));

        service.deliver(request, ACTOR_OID);

        verify(sender, times(3)).sendRoleChangeMessage(any(CcmsSyncProfile.class),
                eq(appId.toString()), eq(Set.of("role-one")), eq(DELIVERY_TIMESTAMP), any(UUID.class));
        verify(sender).sendRoleChangeMessage(any(CcmsSyncProfile.class), eq(otherAppId),
                eq(Set.of("role-two")), eq(DELIVERY_TIMESTAMP), any(UUID.class));
        verify(persistence, never()).markSuccessful(any(CcmsRoleChangeRequest.class), any(String.class));
    }

    @Test
    void doesNotMarkPreviouslyUnsuccessfulProfileSuccessful() {
        var request = request(Set.of(appId), false);
        when(persistence.load(request)).thenReturn(Optional.of(snapshot(Map.of(appId.toString(), Set.of("role")))));

        service.deliver(request, ACTOR_OID);

        verify(sender).sendRoleChangeMessage(any(CcmsSyncProfile.class), eq(appId.toString()),
                eq(Set.of("role")), eq(DELIVERY_TIMESTAMP), any(UUID.class));
        verify(persistence, never()).markSuccessful(any(CcmsRoleChangeRequest.class), any(String.class));
    }

    @Test
    void doesNotSendOrMarkSuccessWhenSnapshotIsMissing() {
        var request = request(Set.of(appId), true);
        when(persistence.load(request)).thenReturn(Optional.empty());

        service.deliver(request, ACTOR_OID);

        verifyNoInteractions(sender);
        verify(persistence, never()).markSuccessful(any(CcmsRoleChangeRequest.class), any(String.class));
    }

    @Test
    void catchesLoadFailureWithoutSendingOrMarkingSuccess() {
        var request = request(Set.of(appId), true);
        when(persistence.load(request))
                .thenThrow(new CcmsSyncException(CcmsSyncException.Reason.INVALID_PROFILE));

        service.deliver(request, ACTOR_OID);

        verifyNoInteractions(sender);
        verify(persistence, never()).markSuccessful(any(CcmsRoleChangeRequest.class), any(String.class));
    }

    @Test
    void sendsOnlyApplicationsInTheDesiredRoleSnapshot() {
        var request = request(Set.of(appId), true);
        var unrelatedApp = UUID.randomUUID().toString();
        var desiredRoles = Map.of(appId.toString(), Set.of("changed-role"));
        var profileWithUnrelatedApplication = new CcmsSyncProfile(profileId, "user-oid", UUID.randomUUID(),
                "First", "Last", "user@example.test", UserType.INTERNAL, null,
                Map.of(unrelatedApp, Set.of("unrelated-role")));
        when(persistence.load(request)).thenReturn(Optional.of(
                new CcmsRoleChangeSnapshot(profileWithUnrelatedApplication, desiredRoles)));

        service.deliver(request, ACTOR_OID);

        verify(sender).sendRoleChangeMessage(eq(profileWithUnrelatedApplication), eq(appId.toString()),
                eq(Set.of("changed-role")), eq(DELIVERY_TIMESTAMP), any(UUID.class));
        verify(sender, never()).sendRoleChangeMessage(any(CcmsSyncProfile.class),
                eq(unrelatedApp), any(), any(LocalDateTime.class), any(UUID.class));
    }

    private CcmsRoleChangeRequest request(Set<UUID> changedAppIds, boolean previouslySynchronised) {
        return new CcmsRoleChangeRequest(profileId, changedAppIds, MUTATION_VERSION, previouslySynchronised);
    }

    private CcmsRoleChangeSnapshot snapshot(Map<String, Set<String>> desiredRolesByApplication) {
        return new CcmsRoleChangeSnapshot(profile, desiredRolesByApplication);
    }
}
