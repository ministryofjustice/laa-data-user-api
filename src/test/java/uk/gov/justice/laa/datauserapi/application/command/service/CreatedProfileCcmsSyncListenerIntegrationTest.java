package uk.gov.justice.laa.datauserapi.application.command.service;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;
import org.springframework.scheduling.annotation.EnableAsync;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;
import org.springframework.test.context.junit.jupiter.SpringJUnitConfig;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.annotation.EnableTransactionManagement;
import org.springframework.transaction.support.AbstractPlatformTransactionManager;
import org.springframework.transaction.support.DefaultTransactionStatus;
import org.springframework.transaction.support.TransactionTemplate;
import uk.gov.justice.laa.datauserapi.application.command.ccms.CreatedProfileCcmsSyncEvent;
import uk.gov.justice.laa.datauserapi.application.command.dto.CcmsProfileSyncOutcome;
import uk.gov.justice.laa.datauserapi.application.command.shared.repository.UserProfileCommandRepository;

import java.time.Duration;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertTimeoutPreemptively;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.clearInvocations;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.timeout;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@SpringJUnitConfig(CreatedProfileCcmsSyncListenerIntegrationTest.Config.class)
class CreatedProfileCcmsSyncListenerIntegrationTest {

    private static final String ACTOR_OID = "actor-oid";

    @Autowired
    private ApplicationEventPublisher publisher;
    @Autowired
    private TransactionTemplate transactionTemplate;
    @Autowired
    private CcmsRoleSyncProfileService profileService;
    @Autowired
    @Qualifier("ccmsRoleSyncExecutor")
    private ThreadPoolTaskExecutor executor;

    @Test
    void startsAsynchronousSyncOnAnExecutorThreadOnlyAfterCommit() {
        UUID profileId = UUID.randomUUID();
        AtomicReference<String> syncThread = new AtomicReference<>();
        when(profileService.syncProfile(profileId, ACTOR_OID)).thenAnswer(invocation -> {
            syncThread.set(Thread.currentThread().getName());
            return CcmsProfileSyncOutcome.SUCCESS;
        });

        transactionTemplate.executeWithoutResult(status -> {
            publisher.publishEvent(new CreatedProfileCcmsSyncEvent(profileId, ACTOR_OID));
            verify(profileService, never()).syncProfile(any(), any());
        });

        verify(profileService, timeout(5000)).syncProfile(profileId, ACTOR_OID);
        assertThat(syncThread.get()).startsWith("ccms-role-sync-");
    }

    @Test
    void doesNotStartSyncWhenTheTransactionRollsBack() throws Exception {
        UUID profileId = UUID.randomUUID();
        clearInvocations(profileService);
        long completedBefore = executor.getThreadPoolExecutor().getCompletedTaskCount();

        transactionTemplate.executeWithoutResult(status -> {
            publisher.publishEvent(new CreatedProfileCcmsSyncEvent(profileId, ACTOR_OID));
            status.setRollbackOnly();
        });

        Thread.sleep(200);
        assertThat(executor.getThreadPoolExecutor().getCompletedTaskCount()).isEqualTo(completedBefore);
        verify(profileService, never()).syncProfile(profileId, ACTOR_OID);
    }

    @Test
    void swallowsExecutorRejectionSoTheCommittedProfileIsKeptForRetry() throws Exception {
        UUID profileId = UUID.randomUUID();
        clearInvocations(profileService);
        CountDownLatch started = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        executor.execute(() -> {
            started.countDown();
            await(release);
        });
        try {
            assertThat(started.await(5, TimeUnit.SECONDS)).isTrue();

            // The single worker is busy and the queue has no capacity, so the async proxy rejects the task.
            transactionTemplate.executeWithoutResult(status ->
                    publisher.publishEvent(new CreatedProfileCcmsSyncEvent(profileId, ACTOR_OID)));

            verify(profileService, never()).syncProfile(profileId, ACTOR_OID);
        } finally {
            release.countDown();
            assertTimeoutPreemptively(Duration.ofSeconds(5), () -> {
                while (executor.getActiveCount() > 0) {
                    Thread.sleep(10);
                }
            });
        }
    }

    private static void await(CountDownLatch latch) {
        try {
            latch.await(5, TimeUnit.SECONDS);
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
        }
    }

    @Configuration(proxyBeanMethods = false)
    @EnableAsync
    @EnableTransactionManagement
    @Import({CcmsRoleSyncService.class, CreatedProfileCcmsSyncListener.class})
    static class Config {
        @Bean
        ThreadPoolTaskExecutor ccmsRoleSyncExecutor() {
            ThreadPoolTaskExecutor executor = new ThreadPoolTaskExecutor();
            executor.setCorePoolSize(1);
            executor.setMaxPoolSize(1);
            executor.setQueueCapacity(0);
            executor.setThreadNamePrefix("ccms-role-sync-");
            return executor;
        }

        @Bean
        PlatformTransactionManager transactionManager() {
            return new AbstractPlatformTransactionManager() {
                @Override
                protected Object doGetTransaction() {
                    return new Object();
                }

                @Override
                protected void doBegin(Object transaction, TransactionDefinition definition) {
                }

                @Override
                protected void doCommit(DefaultTransactionStatus status) {
                }

                @Override
                protected void doRollback(DefaultTransactionStatus status) {
                }
            };
        }

        @Bean
        TransactionTemplate transactionTemplate(PlatformTransactionManager transactionManager) {
            return new TransactionTemplate(transactionManager);
        }

        @Bean
        UserProfileCommandRepository userProfileCommandRepository() {
            return mock(UserProfileCommandRepository.class);
        }

        @Bean
        CcmsRoleSyncProfileService ccmsRoleSyncProfileService() {
            return mock(CcmsRoleSyncProfileService.class);
        }
    }
}
