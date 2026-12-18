package uk.gov.justice.laa.datauserapi.application.command.service;

import static net.logstash.logback.argument.StructuredArguments.kv;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.core.task.TaskRejectedException;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;
import uk.gov.justice.laa.datauserapi.application.command.ccms.CreatedProfileCcmsSyncEvent;
import uk.gov.justice.laa.datauserapi.exception.ExceptionLogFields;

@Slf4j
@Component
@RequiredArgsConstructor
public class CreatedProfileCcmsSyncListener {

    private final CcmsRoleSyncService ccmsRoleSyncService;

    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    public void enqueue(CreatedProfileCcmsSyncEvent event) {
        try {
            ccmsRoleSyncService.syncProfileAsync(event.userProfileId(), event.actorOid());
        } catch (TaskRejectedException ex) {
            log.warn("CCMS sync could not be enqueued for the newly created profile",
                    ExceptionLogFields.exceptionGroup(ex), ExceptionLogFields.exceptionReason(ex),
                    kv("userProfileId", event.userProfileId()),
                    kv("actorEntraOid", event.actorOid()),
                    kv("lastSyncSuccessful", false), ex);
        }
    }
}
