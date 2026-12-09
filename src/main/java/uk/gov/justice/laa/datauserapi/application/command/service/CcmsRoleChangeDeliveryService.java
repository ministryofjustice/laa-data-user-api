package uk.gov.justice.laa.datauserapi.application.command.service;

import static net.logstash.logback.argument.StructuredArguments.kv;

import java.time.Clock;
import java.time.LocalDateTime;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.retry.RetryOperations;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import uk.gov.justice.laa.datauserapi.application.command.dto.CcmsRoleChangeRequest;
import uk.gov.justice.laa.datauserapi.application.command.dto.CcmsRoleChangeSnapshot;
import uk.gov.justice.laa.datauserapi.application.command.registry.SqsClientRegistry;
import uk.gov.justice.laa.datauserapi.exception.CcmsSyncException;
import uk.gov.justice.laa.datauserapi.exception.ExceptionLogFields;

@Service
@Slf4j
public class CcmsRoleChangeDeliveryService {
    private final CcmsRoleChangePersistenceService persistence;
    private final CcmsSyncSender sender;
    private final RetryOperations retry;
    private final Clock clock;
    private final SqsClientRegistry queues;

    public CcmsRoleChangeDeliveryService(CcmsRoleChangePersistenceService persistence, CcmsSyncSender sender,
                                         @Qualifier("ccmsRoleSyncRetry") RetryOperations retry,
                                         @Qualifier("ccmsRoleSyncClock") Clock clock,
                                         SqsClientRegistry queues) {
        this.persistence = persistence;
        this.sender = sender;
        this.retry = retry;
        this.clock = clock;
        this.queues = queues;
    }

    @Async("ccmsRoleSyncExecutor")
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    public void deliver(CcmsRoleChangeRequest request, String actorOid) {
        try {
            var snapshot = persistence.load(request);
            if (snapshot.isEmpty()) {
                log.warn("CCMS role change profile no longer exists",
                        kv("profileId", request.profileId()), kv("actorEntraOid", actorOid));
                return;
            }
            boolean delivered = sendQueues(request, actorOid, snapshot.get());
            if (delivered && request.previouslySynchronised() && !persistence.markSuccessful(request, actorOid)) {
                log.info("CCMS role change result superseded by a profile update",
                        kv("profileId", request.profileId()), kv("actorEntraOid", actorOid));
            }
        } catch (RuntimeException ex) {
            log.error("CCMS role change delivery failed",
                    ExceptionLogFields.exceptionGroup(ex), ExceptionLogFields.exceptionReason(ex),
                    kv("profileId", request.profileId()), kv("actorEntraOid", actorOid), ex);
        }
    }

    private boolean sendQueues(CcmsRoleChangeRequest request, String actorOid, CcmsRoleChangeSnapshot snapshot) {
        boolean successful = true;
        LocalDateTime timestamp = LocalDateTime.now(clock);
        Map<String, String> representativeApps = new HashMap<>();
        Map<String, Set<String>> rolesByQueue = new HashMap<>();
        for (var entry : snapshot.desiredRolesByApplication().entrySet()) {
            var queueUrl = queueUrl(entry.getKey());
            if (queueUrl.isEmpty()) {
                successful = false;
                log.warn("CCMS role change queue is unavailable",
                        kv("profileId", request.profileId()), kv("applicationEntraOid", entry.getKey()),
                        kv("actorEntraOid", actorOid), kv("reason", CcmsSyncException.Reason.DOWNSTREAM_UNAVAILABLE));
                continue;
            }
            String queue = queueUrl.get();
            representativeApps.putIfAbsent(queue, entry.getKey());
            rolesByQueue.computeIfAbsent(queue, key -> new HashSet<>()).addAll(entry.getValue());
        }
        for (var entry : snapshot.profile().rolesByApplication().entrySet()) {
            queueUrl(entry.getKey()).filter(rolesByQueue::containsKey)
                    .ifPresent(queue -> rolesByQueue.get(queue).addAll(entry.getValue()));
        }
        for (var entry : rolesByQueue.entrySet()) {
            String appOid = representativeApps.get(entry.getKey());
            UUID notificationId = UUID.randomUUID();
            try {
                retry.execute(context -> {
                    sender.sendRoleChangeMessage(snapshot.profile(), appOid, Set.copyOf(entry.getValue()),
                            timestamp, notificationId);
                    return null;
                });
            } catch (CcmsSyncException ex) {
                successful = false;
                log.warn("CCMS role change notification failed",
                        ExceptionLogFields.exceptionGroup(ex), ExceptionLogFields.exceptionReason(ex),
                        kv("profileId", request.profileId()), kv("applicationEntraOid", appOid),
                        kv("actorEntraOid", actorOid), ex);
            } catch (RuntimeException ex) {
                successful = false;
                log.error("Unexpected CCMS role change notification failure",
                        ExceptionLogFields.exceptionGroup(ex), ExceptionLogFields.exceptionReason(ex),
                        kv("profileId", request.profileId()), kv("applicationEntraOid", appOid),
                        kv("actorEntraOid", actorOid), ex);
            }
        }
        return successful;
    }

    private java.util.Optional<String> queueUrl(String appOid) {
        return queues.getSqsQueueUrl(appOid).filter(url -> !url.isBlank() && !"NONE".equalsIgnoreCase(url));
    }
}
