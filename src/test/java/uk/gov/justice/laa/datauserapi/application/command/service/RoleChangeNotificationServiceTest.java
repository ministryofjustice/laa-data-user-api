package uk.gov.justice.laa.datauserapi.application.command.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import org.slf4j.LoggerFactory;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;
import org.springframework.context.annotation.Configuration;
import org.springframework.retry.annotation.EnableRetry;
import software.amazon.awssdk.core.exception.ApiCallAttemptTimeoutException;
import software.amazon.awssdk.core.exception.ApiCallTimeoutException;
import software.amazon.awssdk.core.exception.SdkClientException;
import software.amazon.awssdk.services.sqs.SqsClient;
import software.amazon.awssdk.services.sqs.model.SendMessageRequest;
import software.amazon.awssdk.services.sqs.model.SendMessageResponse;
import software.amazon.awssdk.services.sqs.model.SqsException;
import uk.gov.justice.laa.datauserapi.application.command.registry.SqsClientRegistry;
import uk.gov.justice.laa.datauserapi.application.command.dto.CcmsSyncProfile;
import uk.gov.justice.laa.datauserapi.contracts.domain.UserType;
import uk.gov.justice.laa.datauserapi.entity.EntraUser;
import uk.gov.justice.laa.datauserapi.entity.Firm;
import uk.gov.justice.laa.datauserapi.entity.UserProfile;
import uk.gov.justice.laa.datauserapi.exception.CcmsNotificationException;
import uk.gov.justice.laa.datauserapi.exception.CcmsSyncException;

import java.net.SocketTimeoutException;
import java.time.LocalDateTime;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class RoleChangeNotificationServiceTest {

    private static final String APP = "app-oid";
    private static final String QUEUE = "https://sqs/queue";

    @Mock
    private SqsClientRegistry registry;
    @Mock
    private SqsClient sqsClient;

    private RoleChangeNotificationService service;
    private UserProfile profile;
    private Logger logger;
    private ListAppender<ILoggingEvent> appender;

    @BeforeEach
    void setUp() {
        logger = (Logger) LoggerFactory.getLogger(RoleChangeNotificationService.class);
        appender = new ListAppender<>();
        appender.start();
        logger.addAppender(appender);
        service = new RoleChangeNotificationService(registry,
                new ObjectMapper().registerModule(new JavaTimeModule()));
        EntraUser user = EntraUser.builder().entraOid("oid").firstName("A").lastName("B").email("a@b.com").build();
        profile = UserProfile.builder().entraUser(user).legacyUserId(UUID.randomUUID())
                .userType(UserType.EXTERNAL).firm(Firm.builder().code("F1").build()).build();
    }

    @Test
    void skipsWhenNoQueueConfigured() {
        when(registry.getSqsQueueUrl(APP)).thenReturn(Optional.empty());

        assertThat(service.sendMessage(profile, APP, Set.of(), Set.of("R"))).isFalse();
        verifyNoInteractions(sqsClient);
    }

    @Test
    void skipsWhenQueueIsNone() {
        when(registry.getSqsQueueUrl(APP)).thenReturn(Optional.of("none"));

        assertThat(service.sendMessage(profile, APP, Set.of(), Set.of("R"))).isFalse();
    }

    @Test
    void sendsMessageWithVendorNumberForExternalUser() {
        when(registry.getSqsQueueUrl(APP)).thenReturn(Optional.of(QUEUE));
        when(registry.getSqsClient(APP)).thenReturn(Optional.of(sqsClient));
        when(sqsClient.sendMessage(any(SendMessageRequest.class)))
                .thenReturn(SendMessageResponse.builder().messageId("m").build());

        assertThat(service.sendMessage(profile, APP, Collections.emptySet(), Set.of("R"))).isTrue();

        ArgumentCaptor<SendMessageRequest> captor = ArgumentCaptor.forClass(SendMessageRequest.class);
        verify(sqsClient).sendMessage(captor.capture());
        SendMessageRequest request = captor.getValue();
        assertThat(request.queueUrl()).isEqualTo(QUEUE);
        assertThat(request.messageBody()).contains("\"vendorNumber\":\"F1\"");
        assertThat(request.messageGroupId()).isEqualTo(profile.getLegacyUserId().toString());
        assertThat(request.messageAttributes()).containsKey("userType");
    }

    @Test
    void sendsEmptyRolesWithUniqueRoleChangeDeduplicationId() {
        when(registry.getSqsQueueUrl(APP)).thenReturn(Optional.of(QUEUE));
        when(registry.getSqsClient(APP)).thenReturn(Optional.of(sqsClient));
        when(sqsClient.sendMessage(any(SendMessageRequest.class)))
                .thenReturn(SendMessageResponse.builder().messageId("m").build());
        UUID notificationId = UUID.randomUUID();

        service.sendRoleChangeMessage(snapshot(), APP, Set.of(), LocalDateTime.of(2026, 1, 1, 0, 0), notificationId);

        ArgumentCaptor<SendMessageRequest> captor = ArgumentCaptor.forClass(SendMessageRequest.class);
        verify(sqsClient).sendMessage(captor.capture());
        assertThat(captor.getValue().messageBody()).contains("\"responsibilityKey\":[]");
        assertThat(captor.getValue().messageDeduplicationId()).isEqualTo(notificationId.toString());
    }

    @Test
    void omitsVendorNumberForInternalUser() {
        profile.setUserType(UserType.INTERNAL);
        when(registry.getSqsQueueUrl(APP)).thenReturn(Optional.of(QUEUE));
        when(registry.getSqsClient(APP)).thenReturn(Optional.of(sqsClient));
        when(sqsClient.sendMessage(any(SendMessageRequest.class)))
                .thenReturn(SendMessageResponse.builder().messageId("m").build());

        service.sendMessage(profile, APP, Set.of("N"), Set.of());

        ArgumentCaptor<SendMessageRequest> captor = ArgumentCaptor.forClass(SendMessageRequest.class);
        verify(sqsClient).sendMessage(captor.capture());
        assertThat(captor.getValue().messageBody()).doesNotContain("vendorNumber");
    }

    @Test
    void doesNotSendWhenRolesUnchanged() {
        when(registry.getSqsQueueUrl(APP)).thenReturn(Optional.of(QUEUE));
        when(registry.getSqsClient(APP)).thenReturn(Optional.of(sqsClient));

        assertThat(service.sendMessage(profile, APP, Set.of("R"), Set.of("R"))).isTrue();
        verify(sqsClient, never()).sendMessage(any(SendMessageRequest.class));
    }

    @Test
    void doesNotSendWhenClientMissing() {
        when(registry.getSqsQueueUrl(APP)).thenReturn(Optional.of(QUEUE));
        when(registry.getSqsClient(APP)).thenReturn(Optional.empty());

        assertThat(service.sendMessage(profile, APP, Set.of(), Set.of("R"))).isFalse();
    }

    @Test
    void wrapsSendFailures() {
        when(registry.getSqsQueueUrl(APP)).thenReturn(Optional.of(QUEUE));
        when(registry.getSqsClient(APP)).thenReturn(Optional.of(sqsClient));
        SdkClientException failure = SdkClientException.create("down");
        when(sqsClient.sendMessage(any(SendMessageRequest.class))).thenThrow(failure);

        assertThatThrownBy(() -> service.sendMessage(profile, APP, Set.of(), Set.of("R")))
                .isSameAs(failure);
    }

    @Test
    void recoverReturnsFalse() {
        assertThat(service.recoverFromRetryFailure(
                new CcmsNotificationException("x", null), profile, APP, Set.of(), Set.of())).isFalse();
        assertThat(service.recoverFromRetryFailure(
                SdkClientException.create("x"), profile, APP, Set.of(), Set.of())).isFalse();
    }

    @Test
    void wrapsSerializationFailureWithItsCause() throws JsonProcessingException {
        ObjectMapper mapper = mock(ObjectMapper.class);
        JsonProcessingException failure = new JsonProcessingException("invalid JSON") {};
        when(mapper.writeValueAsString(any())).thenThrow(failure);
        RoleChangeNotificationService notification =
                new RoleChangeNotificationService(registry, mapper);
        when(registry.getSqsQueueUrl(APP)).thenReturn(Optional.of(QUEUE));
        when(registry.getSqsClient(APP)).thenReturn(Optional.of(sqsClient));

        assertThatThrownBy(() -> notification.sendMessage(profile, APP, Set.of("R"), Set.of()))
                .isInstanceOf(CcmsNotificationException.class).hasCause(failure);
        verifyNoInteractions(sqsClient);
        assertFailureEvents("CCMS notification attempt failed", "SERIALIZATION_FAILURE", 1);
        assertFailureEvents("All CCMS notification retries failed; continuing with database update",
                "SERIALIZATION_FAILURE", 0);
    }

    @Test
    void springProxyRetriesSdkFailuresThreeTimesThenReturnsFalse() {
        when(registry.getSqsQueueUrl(APP)).thenReturn(Optional.of(QUEUE));
        when(registry.getSqsClient(APP)).thenReturn(Optional.of(sqsClient));
        when(sqsClient.sendMessage(any(SendMessageRequest.class))).thenThrow(SdkClientException.create("unavailable"));

        try (AnnotationConfigApplicationContext context = retryContext()) {
            assertThat(context.getBean(RoleChangeNotificationService.class)
                    .sendMessage(profile, APP, Set.of("R"), Set.of())).isFalse();
        }

        verify(sqsClient, times(3)).sendMessage(any(SendMessageRequest.class));
    }

    @Test
    void springProxyRetriesSerializationFailuresThreeTimesThenReturnsFalse() throws JsonProcessingException {
        ObjectMapper mapper = mock(ObjectMapper.class);
        when(mapper.writeValueAsString(any())).thenThrow(new JsonProcessingException("invalid JSON") {});
        when(registry.getSqsQueueUrl(APP)).thenReturn(Optional.of(QUEUE));
        when(registry.getSqsClient(APP)).thenReturn(Optional.of(sqsClient));

        try (AnnotationConfigApplicationContext context = retryContext(mapper)) {
            assertThat(context.getBean(RoleChangeNotificationService.class)
                    .sendMessage(profile, APP, Set.of("R"), Set.of())).isFalse();
        }

        verify(mapper, times(3)).writeValueAsString(any());
        verifyNoInteractions(sqsClient);
        assertFailureEvents("CCMS notification attempt failed", "SERIALIZATION_FAILURE", 3);
        assertFailureEvents("All CCMS notification retries failed; continuing with database update",
                "SERIALIZATION_FAILURE", 1);
    }

    @Test
    void successfulRetryDoesNotLogHandledFailure() throws JsonProcessingException {
        ObjectMapper mapper = mock(ObjectMapper.class);
        when(mapper.writeValueAsString(any()))
                .thenThrow(new JsonProcessingException("temporary serialization failure") {})
                .thenReturn("{}");
        when(registry.getSqsQueueUrl(APP)).thenReturn(Optional.of(QUEUE));
        when(registry.getSqsClient(APP)).thenReturn(Optional.of(sqsClient));
        when(sqsClient.sendMessage(any(SendMessageRequest.class)))
                .thenReturn(SendMessageResponse.builder().messageId("m").build());

        try (AnnotationConfigApplicationContext context = retryContext(mapper)) {
            assertThat(context.getBean(RoleChangeNotificationService.class)
                    .sendMessage(profile, APP, Set.of("R"), Set.of())).isTrue();
        }

        verify(mapper, times(2)).writeValueAsString(any());
        verify(sqsClient).sendMessage(any(SendMessageRequest.class));
        assertFailureEvents("CCMS notification attempt failed", "SERIALIZATION_FAILURE", 1);
        assertFailureEvents("All CCMS notification retries failed; continuing with database update",
                "SERIALIZATION_FAILURE", 0);
    }

    @Test
    void springProxyDoesNotRetryOrRecoverUnexpectedProgrammingFaults() {
        when(registry.getSqsQueueUrl(APP)).thenReturn(Optional.of(QUEUE));
        when(registry.getSqsClient(APP)).thenReturn(Optional.of(sqsClient));
        IllegalStateException failure = new IllegalStateException("unexpected bug");
        when(sqsClient.sendMessage(any(SendMessageRequest.class))).thenThrow(failure);

        try (AnnotationConfigApplicationContext context = retryContext()) {
            assertThatThrownBy(() -> context.getBean(RoleChangeNotificationService.class)
                    .sendMessage(profile, APP, Set.of("R"), Set.of())).isSameAs(failure);
        }

        verify(sqsClient).sendMessage(any(SendMessageRequest.class));
    }

    private AnnotationConfigApplicationContext retryContext() {
        return retryContext(new ObjectMapper().registerModule(new JavaTimeModule()));
    }

    private AnnotationConfigApplicationContext retryContext(ObjectMapper mapper) {
        AnnotationConfigApplicationContext context = new AnnotationConfigApplicationContext();
        context.register(RetryConfiguration.class);
        context.registerBean(SqsClientRegistry.class, () -> registry);
        context.registerBean(ObjectMapper.class, () -> mapper);
        context.register(RoleChangeNotificationService.class);
        context.refresh();
        return context;
    }

    @Configuration
    @EnableRetry(proxyTargetClass = true)
    static class RetryConfiguration {
    }

    @Test
    void skipsWhenQueueBecomesNoneBetweenLookups() {
        when(registry.getSqsQueueUrl(APP)).thenReturn(Optional.of(QUEUE), Optional.of("NONE"));
        when(registry.getSqsClient(APP)).thenReturn(Optional.of(sqsClient));

        assertThat(service.sendMessage(profile, APP, Set.of(), Set.of("R"))).isFalse();
        verifyNoInteractions(sqsClient);
    }

    @ParameterizedTest
    @MethodSource("downstreamFailures")
    void syncMessageClassifiesDownstreamFailure(RuntimeException failure, CcmsSyncException.Reason reason) {
        when(registry.getSqsQueueUrl(APP)).thenReturn(Optional.of(QUEUE));
        when(registry.getSqsClient(APP)).thenReturn(Optional.of(sqsClient));
        when(sqsClient.sendMessage(any(SendMessageRequest.class))).thenThrow(failure);

        assertThatThrownBy(() -> service.sendSyncMessage(snapshot(), APP, Set.of("R"), LocalDateTime.of(2026, 1, 1, 0, 0)))
                .isInstanceOfSatisfying(CcmsSyncException.class,
                        ex -> {
                            assertThat(ex.reason()).isEqualTo(reason);
                            assertThat(ex).hasCause(failure);
                        });
    }

    private static Stream<Arguments> downstreamFailures() {
        return Stream.of(
                Arguments.of(ApiCallTimeoutException.create(1000), CcmsSyncException.Reason.DOWNSTREAM_TIMEOUT),
                Arguments.of(ApiCallAttemptTimeoutException.create(1000), CcmsSyncException.Reason.DOWNSTREAM_TIMEOUT),
                Arguments.of(SdkClientException.create("unreachable"), CcmsSyncException.Reason.DOWNSTREAM_UNAVAILABLE),
                Arguments.of(SdkClientException.create("read timed out", new SocketTimeoutException()),
                        CcmsSyncException.Reason.DOWNSTREAM_TIMEOUT),
                Arguments.of(SqsException.builder().statusCode(503).message("Unavailable").build(),
                        CcmsSyncException.Reason.DOWNSTREAM_UNAVAILABLE),
                Arguments.of(SqsException.builder().statusCode(429).message("Throttled").build(),
                        CcmsSyncException.Reason.DOWNSTREAM_UNAVAILABLE),
                Arguments.of(SqsException.builder().statusCode(504).message("Timeout").build(),
                        CcmsSyncException.Reason.DOWNSTREAM_TIMEOUT),
                Arguments.of(SqsException.builder().statusCode(500).message("Unexpected").build(),
                        CcmsSyncException.Reason.DOWNSTREAM_REJECTED));
    }

    @Test
    void syncMessageRejectsUnexpectedResponse() {
        when(registry.getSqsQueueUrl(APP)).thenReturn(Optional.of(QUEUE));
        when(registry.getSqsClient(APP)).thenReturn(Optional.of(sqsClient));
        when(sqsClient.sendMessage(any(SendMessageRequest.class))).thenReturn(SendMessageResponse.builder().build());

        assertThatThrownBy(() -> service.sendSyncMessage(snapshot(), APP, Set.of("R"), LocalDateTime.of(2026, 1, 1, 0, 0)))
                .isInstanceOfSatisfying(CcmsSyncException.class,
                        ex -> assertThat(ex.reason()).isEqualTo(CcmsSyncException.Reason.INVALID_RESPONSE));
    }

    @AfterEach
    void tearDown() {
        logger.detachAppender(appender);
        appender.stop();
    }

    private void assertFailureEvents(String message, String reason, int expectedCount) {
        List<ILoggingEvent> events = appender.list.stream()
                .filter(event -> message.equals(event.getMessage()))
                .toList();
        assertThat(events).hasSize(expectedCount).allSatisfy(event -> {
            assertThat(event.getArgumentArray()).extracting(Object::toString)
                    .contains("exception_group=ccms_notification",
                            "exception_reason=" + reason.toLowerCase(java.util.Locale.ROOT));
            assertThat(event.getThrowableProxy()).isNotNull();
        });
    }

    @Test
    void syncMessageReportsMissingClientAsUnavailable() {
        when(registry.getSqsQueueUrl(APP)).thenReturn(Optional.of(QUEUE));
        when(registry.getSqsClient(APP)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.sendSyncMessage(snapshot(), APP, Set.of("R"), LocalDateTime.of(2026, 1, 1, 0, 0)))
                .isInstanceOfSatisfying(CcmsSyncException.class,
                        ex -> assertThat(ex.reason()).isEqualTo(CcmsSyncException.Reason.DOWNSTREAM_UNAVAILABLE));
    }

    @Test
    void syncRetriesKeepThePayloadAndDeduplicationIdStable() {
        when(registry.getSqsQueueUrl(APP)).thenReturn(Optional.of(QUEUE));
        when(registry.getSqsClient(APP)).thenReturn(Optional.of(sqsClient));
        when(sqsClient.sendMessage(any(SendMessageRequest.class)))
                .thenReturn(SendMessageResponse.builder().messageId("message").build());
        var snapshot = snapshot();
        var timestamp = LocalDateTime.of(2026, 1, 1, 0, 0);

        service.sendSyncMessage(snapshot, APP, Set.of("R", "OTHER"), timestamp);
        service.sendSyncMessage(snapshot, APP, Set.of("OTHER", "R"), timestamp);

        var requests = ArgumentCaptor.forClass(SendMessageRequest.class);
        verify(sqsClient, times(2)).sendMessage(requests.capture());
        assertThat(requests.getAllValues().get(0)).isEqualTo(requests.getAllValues().get(1));
        assertThat(requests.getValue().messageBody()).contains("\"vendorNumber\":\"F1\"", "\"timestampNow\":\"2026-01-01T00:00:00.000Z\"");
    }

    @Test
    void differentApplicationsDoNotDeduplicateEachOthersMessages() {
        when(registry.getSqsQueueUrl(APP)).thenReturn(Optional.of(QUEUE));
        when(registry.getSqsClient(APP)).thenReturn(Optional.of(sqsClient));
        when(registry.getSqsQueueUrl("other")).thenReturn(Optional.of(QUEUE));
        when(registry.getSqsClient("other")).thenReturn(Optional.of(sqsClient));
        when(sqsClient.sendMessage(any(SendMessageRequest.class)))
                .thenReturn(SendMessageResponse.builder().messageId("message").build());
        var snapshot = snapshot();
        var timestamp = LocalDateTime.of(2026, 1, 1, 0, 0);

        service.sendSyncMessage(snapshot, APP, Set.of("R"), timestamp);
        service.sendSyncMessage(snapshot, "other", Set.of("R"), timestamp);

        var requests = ArgumentCaptor.forClass(SendMessageRequest.class);
        verify(sqsClient, times(2)).sendMessage(requests.capture());
        assertThat(requests.getAllValues()).extracting(SendMessageRequest::messageDeduplicationId).doesNotHaveDuplicates();
    }

    @Test
    void syncSerializationFailurePreservesCauseAndIsNotLoggedByTransport() throws JsonProcessingException {
        var mapper = mock(ObjectMapper.class);
        var failure = new JsonProcessingException("invalid JSON") {};
        when(mapper.writeValueAsString(any())).thenThrow(failure);
        when(registry.getSqsQueueUrl(APP)).thenReturn(Optional.of(QUEUE));
        when(registry.getSqsClient(APP)).thenReturn(Optional.of(sqsClient));
        var notification = new RoleChangeNotificationService(registry, mapper);

        assertThatThrownBy(() -> notification.sendSyncMessage(snapshot(), APP, Set.of("R"),
                LocalDateTime.of(2026, 1, 1, 0, 0)))
                .isInstanceOfSatisfying(CcmsSyncException.class, ex -> {
                    assertThat(ex.reason()).isEqualTo(CcmsSyncException.Reason.MESSAGE_PREPARATION_FAILURE);
                    assertThat(ex.getCause()).hasCause(failure);
                });
        verifyNoInteractions(sqsClient);
        assertThat(appender.list).isEmpty();
    }

    private CcmsSyncProfile snapshot() {
        return new CcmsSyncProfile(UUID.randomUUID(), "oid", profile.getLegacyUserId(), "A", "B", "a@b.com",
                profile.getUserType(), "F1", Map.of(APP, Set.of("R")));
    }

}
