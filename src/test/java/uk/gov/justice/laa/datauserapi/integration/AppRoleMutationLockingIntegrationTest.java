package uk.gov.justice.laa.datauserapi.integration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.reset;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;

import jakarta.persistence.EntityManager;
import jakarta.persistence.EntityManagerFactory;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import javax.sql.DataSource;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.postgresql.ds.PGSimpleDataSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;
import org.springframework.data.jpa.repository.config.EnableJpaRepositories;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.orm.jpa.JpaTransactionManager;
import org.springframework.orm.jpa.EntityManagerHolder;
import org.springframework.orm.jpa.LocalContainerEntityManagerFactoryBean;
import org.springframework.orm.jpa.SharedEntityManagerCreator;
import org.springframework.orm.jpa.vendor.HibernateJpaVendorAdapter;
import org.springframework.test.context.junit.jupiter.SpringJUnitConfig;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.EnableTransactionManagement;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.scheduling.annotation.EnableAsync;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;
import org.springframework.retry.RetryOperations;
import org.springframework.retry.support.RetryTemplate;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import uk.gov.justice.laa.datauserapi.application.command.mapper.AppRoleMutationMapper;
import uk.gov.justice.laa.datauserapi.application.command.mapper.CcmsSyncProfileMapper;
import uk.gov.justice.laa.datauserapi.application.command.registry.SqsClientRegistry;
import uk.gov.justice.laa.datauserapi.application.command.handler.RemoveAppRolesHandler;
import uk.gov.justice.laa.datauserapi.application.command.policy.RoleManagementPermissionPolicy;
import uk.gov.justice.laa.datauserapi.application.command.service.AppRoleMutationService;
import uk.gov.justice.laa.datauserapi.application.command.service.AppRoleMutationValidator;
import uk.gov.justice.laa.datauserapi.application.command.service.RoleManagementPolicyInputResolver;
import uk.gov.justice.laa.datauserapi.application.command.service.TechServicesRoleGroupUpdater;
import uk.gov.justice.laa.datauserapi.application.command.service.CcmsRoleChangeDeliveryService;
import uk.gov.justice.laa.datauserapi.application.command.service.CcmsRoleChangePersistenceService;
import uk.gov.justice.laa.datauserapi.application.command.service.CcmsSyncSender;
import uk.gov.justice.laa.datauserapi.application.command.service.RoleMutationCompletionService;
import uk.gov.justice.laa.datauserapi.application.command.shared.repository.AppCommandRepository;
import uk.gov.justice.laa.datauserapi.application.command.shared.repository.AppRoleCommandRepository;
import uk.gov.justice.laa.datauserapi.application.command.shared.repository.EntraUserCommandRepository;
import uk.gov.justice.laa.datauserapi.application.command.shared.repository.RoleAssignmentCommandRepository;
import uk.gov.justice.laa.datauserapi.application.command.shared.repository.UserProfileCommandRepository;
import uk.gov.justice.laa.datauserapi.application.command.userprofile.AssignAppRolesCommand;
import uk.gov.justice.laa.datauserapi.application.command.userprofile.RemoveAppRolesCommand;
import uk.gov.justice.laa.datauserapi.application.command.userprofile.UpdateAppRolesCommand;
import uk.gov.justice.laa.datauserapi.client.ts.TechServicesClient;
import uk.gov.justice.laa.datauserapi.contracts.domain.UserType;
import uk.gov.justice.laa.datauserapi.dto.AuthenticatedAppRole;
import uk.gov.justice.laa.datauserapi.dto.AuthenticatedEntraUser;
import uk.gov.justice.laa.datauserapi.dto.AuthenticatedUserProfile;
import uk.gov.justice.laa.datauserapi.entity.EntraUser;
import uk.gov.justice.laa.datauserapi.model.Permission;
import uk.gov.justice.laa.datauserapi.exception.CcmsSyncException;
import uk.gov.justice.laa.datauserapi.exception.RoleManagementValidationException;
import uk.gov.justice.laa.datauserapi.exception.RoleManagementOwnershipChangedException;
import java.time.Clock;

@SpringJUnitConfig(AppRoleMutationLockingIntegrationTest.Config.class)
@Testcontainers
class AppRoleMutationLockingIntegrationTest {
    @Container
    @SuppressWarnings("resource")
    static final PostgreSQLContainer<?> POSTGRES = new PostgreSQLContainer<>("postgres:17-alpine")
            .withInitScript("silas-status-refresh-schema.sql");

    private static final UUID ACCOUNT_ID = new UUID(0, 101);
    private static final UUID USER_OID = new UUID(0, 102);
    private static final UUID PROFILE_ID = new UUID(0, 103);
    private static final UUID APP_ID = new UUID(0, 104);
    private static final UUID ROLE_ID = new UUID(0, 105);

    @Autowired private JdbcTemplate jdbc;
    @Autowired private PlatformTransactionManager transactionManager;
    @Autowired private EntraUserCommandRepository users;
    @Autowired private AppRoleMutationService service;
    @Autowired private RemoveAppRolesHandler removeHandler;
    @Autowired private CcmsSyncSender ccmsSender;
    @Autowired private CcmsRoleChangePersistenceService roleChangePersistence;
    @Autowired private RoleAssignmentCommandRepository assignmentRepository;
    @Autowired private TechServicesClient techServicesClient;
    @Autowired private EntityManagerFactory entityManagerFactory;
    @Autowired private RoleManagementPolicyInputResolver policyResolver;
    @Autowired private SqsClientRegistry queues;

    @BeforeEach
    void seed() {
        reset(ccmsSender);
        reset(techServicesClient);
        reset(queues);
        org.mockito.Mockito.when(queues.getSqsQueueUrl(any(String.class)))
                .thenAnswer(invocation -> java.util.Optional.of("queue/" + invocation.getArgument(0, String.class)));
        jdbc.execute("TRUNCATE entra_user, user_profile, app_role, user_profile_app_role, app CASCADE");
        jdbc.update("""
                INSERT INTO entra_user (id, entra_oid, first_name, last_name, email, status, enabled)
                VALUES (?, ?, 'First', 'Last', 'user@example.test', 'ACTIVE', TRUE)
                """, ACCOUNT_ID, USER_OID.toString());
        jdbc.update("""
                INSERT INTO app (id, name, description, app_type, ordinal, url, enabled, entra_oid, security_group_oid)
                VALUES (?, 'Application', 'Application description', 'LAA', 1,
                    'https://application.example.test', TRUE, 'app-oid', 'security-group')
                """, APP_ID);
        jdbc.update("""
                INSERT INTO app_role (id, app_id, name, description, ordinal, role_identifier,
                    authz_role, legacy_sync)
                VALUES (?, ?, 'Role', 'Role description', 1, 'ROLE', FALSE, FALSE)
                """, ROLE_ID, APP_ID);
        jdbc.update("""
                INSERT INTO user_profile (id, entra_user_id, user_type, active_profile, status,
                    silas_status, last_sync_successful, legacy_user_id)
                VALUES (?, ?, 'INTERNAL', TRUE, 'COMPLETE', 'COMPLETE', TRUE, ?)
                """, PROFILE_ID, ACCOUNT_ID, UUID.randomUUID());
        jdbc.update("INSERT INTO user_profile_app_role (user_profile_id, app_role_id) VALUES (?, ?)",
                PROFILE_ID, ROLE_ID);
    }

    @Test
    void disabledAssigningApplicationStillRestrictsNonAuthzRoleButCannotGrantAssignment() {
        UUID assigningAppId = UUID.randomUUID();
        UUID assigningRoleId = UUID.randomUUID();
        jdbc.update("""
                INSERT INTO app (id, name, description, app_type, ordinal, url, enabled, entra_oid, security_group_oid)
                VALUES (?, 'Assigning application', 'Description', 'LAA', 2,
                    'https://assigning.example.test', FALSE, 'assigning-oid', 'assigning-group')
                """, assigningAppId);
        jdbc.update("""
                INSERT INTO app_role (id, app_id, name, description, ordinal, role_identifier, authz_role, legacy_sync)
                VALUES (?, ?, 'Assigning role', 'Description', 1, 'ASSIGNING', FALSE, FALSE)
                """, assigningRoleId, assigningAppId);
        jdbc.update("INSERT INTO role_assignment (assigning_role_id, assignable_role_id) VALUES (?, ?)",
                assigningRoleId, ROLE_ID);
        jdbc.update("DELETE FROM user_profile_app_role WHERE user_profile_id = ? AND app_role_id = ?",
                PROFILE_ID, ROLE_ID);
        AuthenticatedEntraUser assigningActor = actorWithRole(assigningRoleId);

        assertThat(assignmentRepository.findRoleIdsWithAssignmentRestrictions(Set.of(ROLE_ID)))
                .containsExactly(ROLE_ID);
        assertThat(assignmentRepository.findRoleIdsAllowedForAssignment(Set.of(ROLE_ID), Set.of(assigningRoleId)))
                .isEmpty();
        assertThatThrownBy(() -> service.assign(new AssignAppRolesCommand(PROFILE_ID, Set.of(ROLE_ID)), assigningActor))
                .isInstanceOf(RoleManagementValidationException.class);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM user_profile_app_role WHERE user_profile_id = ?",
                Integer.class, PROFILE_ID)).isZero();
        org.mockito.Mockito.verifyNoInteractions(techServicesClient);

        jdbc.update("UPDATE app SET enabled = TRUE WHERE id = ?", assigningAppId);
        assertThat(assignmentRepository.findRoleIdsAllowedForAssignment(Set.of(ROLE_ID), Set.of(assigningRoleId)))
                .containsExactly(ROLE_ID);
        assertThat(service.assign(new AssignAppRolesCommand(PROFILE_ID, Set.of(ROLE_ID)), assigningActor)
                .result().success()).isTrue();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM user_profile_app_role WHERE user_profile_id = ?",
                Integer.class, PROFILE_ID)).isEqualTo(1);
        org.mockito.Mockito.verify(techServicesClient).updateUserSecurityGroups(USER_OID.toString(),
                Set.of("security-group"));
    }

    @Test
    void lockedUpdateRechecksRolesLoadedByPolicyInRequestScopedEntityManager() {
        UUID replacementId = UUID.randomUUID();
        jdbc.update("""
                INSERT INTO app_role (id, app_id, name, description, ordinal, role_identifier, authz_role, legacy_sync)
                VALUES (?, ?, 'Replacement', 'Description', 2, 'REPLACEMENT', FALSE, FALSE)
                """, replacementId, APP_ID);
        jdbc.update("DELETE FROM user_profile_app_role WHERE user_profile_id = ?", PROFILE_ID);
        UpdateAppRolesCommand command = new UpdateAppRolesCommand(PROFILE_ID, Map.of(APP_ID, Set.of(replacementId)));
        AuthenticatedEntraUser assignOnlyActor = actorWithPermissions(Permission.ASSIGN_INTERNAL_USER_ROLES);
        EntityManager requestEntityManager = entityManagerFactory.createEntityManager();
        TransactionSynchronizationManager.bindResource(entityManagerFactory, new EntityManagerHolder(requestEntityManager));
        try {
            assertThat(policyResolver.resolve(command).requiredPermissions())
                    .containsExactly(Permission.ASSIGN_INTERNAL_USER_ROLES);
            jdbc.update("INSERT INTO user_profile_app_role (user_profile_id, app_role_id) VALUES (?, ?)",
                    PROFILE_ID, ROLE_ID);

            assertThatThrownBy(() -> service.update(command, assignOnlyActor))
                    .isInstanceOf(AccessDeniedException.class);
            assertThat(jdbc.queryForList("SELECT app_role_id FROM user_profile_app_role WHERE user_profile_id = ?",
                    UUID.class, PROFILE_ID)).containsExactly(ROLE_ID);
            org.mockito.Mockito.verifyNoInteractions(techServicesClient);
        } finally {
            TransactionSynchronizationManager.unbindResource(entityManagerFactory);
            requestEntityManager.close();
        }
    }

    @Test
    void updateThatBecomesNoOpRechecksVisibilityUnderTheLock() {
        jdbc.update("DELETE FROM user_profile_app_role WHERE user_profile_id = ?", PROFILE_ID);
        UpdateAppRolesCommand command = new UpdateAppRolesCommand(PROFILE_ID, Map.of(APP_ID, Set.of(ROLE_ID)));
        AuthenticatedEntraUser assignOnlyActor = actorWithPermissions(Permission.ASSIGN_INTERNAL_USER_ROLES);
        EntityManager requestEntityManager = entityManagerFactory.createEntityManager();
        TransactionSynchronizationManager.bindResource(entityManagerFactory, new EntityManagerHolder(requestEntityManager));
        try {
            assertThat(policyResolver.resolve(command).requireProfileVisibility()).isFalse();
            jdbc.update("INSERT INTO user_profile_app_role (user_profile_id, app_role_id) VALUES (?, ?)",
                    PROFILE_ID, ROLE_ID);

            assertThatThrownBy(() -> service.update(command, assignOnlyActor))
                    .isInstanceOf(AccessDeniedException.class);
            assertThat(jdbc.queryForList("SELECT app_role_id FROM user_profile_app_role WHERE user_profile_id = ?",
                    UUID.class, PROFILE_ID)).containsExactly(ROLE_ID);
            org.mockito.Mockito.verifyNoInteractions(techServicesClient);
        } finally {
            TransactionSynchronizationManager.unbindResource(entityManagerFactory);
            requestEntityManager.close();
        }
    }

    @Test
    void lockedAssignmentPreservesRolesAddedAfterPolicyRead() {
        UUID addedAppId = UUID.randomUUID();
        UUID concurrentRoleId = UUID.randomUUID();
        UUID requestedRoleId = UUID.randomUUID();
        jdbc.update("""
                INSERT INTO app (id, name, description, app_type, ordinal, url, enabled, entra_oid, security_group_oid)
                VALUES (?, 'Other application', 'Description', 'LAA', 2,
                    'https://other.example.test', TRUE, 'other-oid', 'other-group')
                """, addedAppId);
        jdbc.update("""
                INSERT INTO app_role (id, app_id, name, description, ordinal, role_identifier, authz_role, legacy_sync)
                VALUES (?, ?, 'Concurrent', 'Description', 1, 'CONCURRENT', FALSE, FALSE),
                       (?, ?, 'Requested', 'Description', 2, 'REQUESTED', FALSE, FALSE)
                """, concurrentRoleId, addedAppId, requestedRoleId, APP_ID);
        AssignAppRolesCommand command = new AssignAppRolesCommand(PROFILE_ID, Set.of(requestedRoleId));
        EntityManager requestEntityManager = entityManagerFactory.createEntityManager();
        TransactionSynchronizationManager.bindResource(entityManagerFactory, new EntityManagerHolder(requestEntityManager));
        try {
            policyResolver.resolve(command);
            jdbc.update("INSERT INTO user_profile_app_role (user_profile_id, app_role_id) VALUES (?, ?)",
                    PROFILE_ID, concurrentRoleId);

            assertThat(service.assign(command, actor()).result().success()).isTrue();
            assertThat(jdbc.queryForList("SELECT app_role_id FROM user_profile_app_role WHERE user_profile_id = ?",
                    UUID.class, PROFILE_ID)).containsExactlyInAnyOrder(ROLE_ID, concurrentRoleId, requestedRoleId);
            org.mockito.Mockito.verify(techServicesClient).updateUserSecurityGroups(USER_OID.toString(),
                    Set.of("security-group", "other-group"));
        } finally {
            TransactionSynchronizationManager.unbindResource(entityManagerFactory);
            requestEntityManager.close();
        }
    }

    @Test
    void lockedMutationRefreshesAccountLoadedInRequestScopedEntityManager() {
        UUID replacementId = UUID.randomUUID();
        UUID changedOid = UUID.randomUUID();
        jdbc.update("""
                INSERT INTO app_role (id, app_id, name, description, ordinal, role_identifier, authz_role, legacy_sync)
                VALUES (?, ?, 'Replacement', 'Description', 2, 'REPLACEMENT', FALSE, FALSE)
                """, replacementId, APP_ID);
        AssignAppRolesCommand command = new AssignAppRolesCommand(PROFILE_ID, Set.of(replacementId));
        EntityManager requestEntityManager = entityManagerFactory.createEntityManager();
        TransactionSynchronizationManager.bindResource(entityManagerFactory, new EntityManagerHolder(requestEntityManager));
        try {
            assertThat(requestEntityManager.find(EntraUser.class, ACCOUNT_ID).getEntraOid()).isEqualTo(USER_OID.toString());
            policyResolver.resolve(command);
            jdbc.update("UPDATE entra_user SET entra_oid = ? WHERE id = ?", changedOid.toString(), ACCOUNT_ID);

            assertThat(service.assign(command, actor()).result().success()).isTrue();
            org.mockito.Mockito.verify(techServicesClient)
                    .updateUserSecurityGroups(changedOid.toString(), Set.of("security-group"));
        } finally {
            TransactionSynchronizationManager.unbindResource(entityManagerFactory);
            requestEntityManager.close();
        }
    }

    @Test
    void lockedMutationRechecksFirmLoadedByPolicyInRequestScopedEntityManager() {
        UUID firstFirmId = UUID.randomUUID();
        UUID secondFirmId = UUID.randomUUID();
        jdbc.update("INSERT INTO firm (id, name, code, enabled) VALUES (?, 'First firm', 'ONE', TRUE)", firstFirmId);
        jdbc.update("INSERT INTO firm (id, name, code, enabled) VALUES (?, 'Second firm', 'TWO', TRUE)", secondFirmId);
        jdbc.update("UPDATE user_profile SET user_type = 'EXTERNAL', firm_id = ? WHERE id = ?",
                firstFirmId, PROFILE_ID);
        RemoveAppRolesCommand command = new RemoveAppRolesCommand(PROFILE_ID, null, null);
        AuthenticatedAppRole role = new AuthenticatedAppRole(UUID.randomUUID(), "Admin", 0, "ADMIN",
                false, null, null, "Admin", true, null, Set.of(Permission.REMOVE_EXTERNAL_USER_ROLES));
        AuthenticatedEntraUser externalActor = AuthenticatedEntraUser.builder()
                .activeProfile(AuthenticatedUserProfile.builder().activeProfile(true).userType(UserType.EXTERNAL)
                        .firmId(firstFirmId).appRoles(Set.of(role)).build()).build();
        EntityManager requestEntityManager = entityManagerFactory.createEntityManager();
        TransactionSynchronizationManager.bindResource(entityManagerFactory, new EntityManagerHolder(requestEntityManager));
        try {
            assertThat(policyResolver.resolve(command).targetFirmId()).isEqualTo(firstFirmId);
            jdbc.update("UPDATE user_profile SET firm_id = ? WHERE id = ?", secondFirmId, PROFILE_ID);

            assertThatThrownBy(() -> service.remove(command, externalActor)).isInstanceOf(AccessDeniedException.class);
            org.mockito.Mockito.verifyNoInteractions(techServicesClient);
        } finally {
            TransactionSynchronizationManager.unbindResource(entityManagerFactory);
            requestEntityManager.close();
        }
    }

    @Test
    void ownershipChangeWhileWaitingForAccountLockAbortsMutation() throws Exception {
        UUID newAccountId = UUID.randomUUID();
        jdbc.update("""
                INSERT INTO entra_user (id, entra_oid, first_name, last_name, email, status, enabled)
                VALUES (?, ?, 'Other', 'User', 'other@example.test', 'ACTIVE', TRUE)
                """, newAccountId, UUID.randomUUID().toString());
        CountDownLatch accountLocked = new CountDownLatch(1);
        CountDownLatch changeOwner = new CountDownLatch(1);
        CountDownLatch policyRead = new CountDownLatch(1);
        ExecutorService executor = Executors.newFixedThreadPool(2);
        try {
            final Future<?> lockOwner = executor.submit(() -> new TransactionTemplate(transactionManager)
                    .executeWithoutResult(status -> {
                        users.findByIdForUpdate(ACCOUNT_ID).orElseThrow();
                        accountLocked.countDown();
                        await(changeOwner);
                        jdbc.update("UPDATE user_profile SET entra_user_id = ? WHERE id = ?", newAccountId, PROFILE_ID);
                    }));
            assertThat(accountLocked.await(10, TimeUnit.SECONDS)).isTrue();
            final Future<?> mutation = executor.submit(() -> {
                EntityManager requestEntityManager = entityManagerFactory.createEntityManager();
                TransactionSynchronizationManager.bindResource(
                        entityManagerFactory, new EntityManagerHolder(requestEntityManager));
                try {
                    AssignAppRolesCommand command = new AssignAppRolesCommand(PROFILE_ID, Set.of(ROLE_ID));
                    policyResolver.resolve(command);
                    policyRead.countDown();
                    service.assign(command, actor());
                } finally {
                    TransactionSynchronizationManager.unbindResource(entityManagerFactory);
                    requestEntityManager.close();
                }
            });
            assertThat(policyRead.await(10, TimeUnit.SECONDS)).isTrue();
            awaitWaitingOnLock();
            changeOwner.countDown();
            lockOwner.get(10, TimeUnit.SECONDS);
            assertThatThrownBy(() -> mutation.get(10, TimeUnit.SECONDS))
                    .hasCauseInstanceOf(RoleManagementOwnershipChangedException.class);
            assertThat(jdbc.queryForObject("SELECT entra_user_id FROM user_profile WHERE id = ?",
                    UUID.class, PROFILE_ID)).isEqualTo(newAccountId);
            org.mockito.Mockito.verifyNoInteractions(techServicesClient);
        } finally {
            changeOwner.countDown();
            executor.shutdownNow();
        }
    }

    @Test
    void finalLegacyRoleRemovalSendsEmptyRolesAfterCommitAndRecordsSuccess() throws Exception {
        jdbc.update("UPDATE app_role SET legacy_sync = TRUE WHERE id = ?", ROLE_ID);
        CountDownLatch sent = new CountDownLatch(1);
        doAnswer(invocation -> {
            assertThat(jdbc.queryForObject("SELECT count(*) FROM user_profile_app_role WHERE user_profile_id = ?",
                    Integer.class, PROFILE_ID)).isZero();
            assertThat(jdbc.queryForObject("SELECT last_sync_successful FROM user_profile WHERE id = ?",
                    Boolean.class, PROFILE_ID)).isFalse();
            sent.countDown();
            return null;
        }).when(ccmsSender).sendRoleChangeMessage(any(), eq("app-oid"), eq(Set.of()), any(), any());

        assertThat(removeHandler.handle(new RemoveAppRolesCommand(PROFILE_ID, null, Set.of(ROLE_ID)), actor())
                .success()).isTrue();
        assertThat(sent.await(10, TimeUnit.SECONDS)).isTrue();
        awaitSyncFlag(true);
    }

    @Test
    void removingFinalRoleOfApplicationSendsUnchangedRolesSharingQueueAfterCommit() throws Exception {
        UUID retainedAppId = UUID.randomUUID();
        UUID retainedRoleId = UUID.randomUUID();
        UUID unrelatedAppId = UUID.randomUUID();
        UUID unrelatedRoleId = UUID.randomUUID();
        jdbc.update("UPDATE app_role SET legacy_sync = TRUE WHERE id = ?", ROLE_ID);
        jdbc.update("""
                INSERT INTO app (id, name, description, app_type, ordinal, enabled, entra_oid)
                VALUES (?, 'Retained app', 'Description', 'LAA', 2, TRUE, 'retained-app'),
                       (?, 'Unrelated app', 'Description', 'LAA', 3, TRUE, 'unrelated-app')
                """, retainedAppId, unrelatedAppId);
        jdbc.update("""
                INSERT INTO app_role (id, app_id, name, ordinal, role_identifier, authz_role, legacy_sync)
                VALUES (?, ?, 'Retained role', 1, 'RETAINED', FALSE, TRUE),
                       (?, ?, 'Unrelated role', 1, 'UNRELATED', FALSE, TRUE)
                """, retainedRoleId, retainedAppId, unrelatedRoleId, unrelatedAppId);
        jdbc.update("""
                INSERT INTO user_profile_app_role (user_profile_id, app_role_id) VALUES (?, ?), (?, ?)
                """, PROFILE_ID, retainedRoleId, PROFILE_ID, unrelatedRoleId);
        org.mockito.Mockito.when(queues.getSqsQueueUrl("app-oid")).thenReturn(java.util.Optional.of("shared-queue"));
        org.mockito.Mockito.when(queues.getSqsQueueUrl("retained-app")).thenReturn(java.util.Optional.of("shared-queue"));
        CountDownLatch sent = new CountDownLatch(1);
        doAnswer(invocation -> {
            assertThat(jdbc.queryForList("SELECT app_role_id FROM user_profile_app_role WHERE user_profile_id = ?",
                    UUID.class, PROFILE_ID)).containsExactlyInAnyOrder(retainedRoleId, unrelatedRoleId);
            sent.countDown();
            return null;
        }).when(ccmsSender).sendRoleChangeMessage(any(), eq("app-oid"), eq(Set.of("RETAINED")), any(), any());

        assertThat(removeHandler.handle(new RemoveAppRolesCommand(PROFILE_ID, null, Set.of(ROLE_ID)), actor())
                .success()).isTrue();

        assertThat(sent.await(10, TimeUnit.SECONDS)).isTrue();
        awaitSyncFlag(true);
        org.mockito.Mockito.verify(ccmsSender).sendRoleChangeMessage(
                any(), eq("app-oid"), eq(Set.of("RETAINED")), any(), any());
        org.mockito.Mockito.verifyNoMoreInteractions(ccmsSender);
    }

    @Test
    void finalLegacyRoleDeliveryFailureRetainsUnsuccessfulFlag() throws Exception {
        jdbc.update("UPDATE app_role SET legacy_sync = TRUE WHERE id = ?", ROLE_ID);
        doThrow(new CcmsSyncException(CcmsSyncException.Reason.DOWNSTREAM_UNAVAILABLE)).when(ccmsSender)
                .sendRoleChangeMessage(any(), eq("app-oid"), eq(Set.of()), any(), any());

        assertThat(removeHandler.handle(new RemoveAppRolesCommand(PROFILE_ID, null, Set.of(ROLE_ID)), actor())
                .success()).isTrue();
        org.mockito.Mockito.verify(ccmsSender, org.mockito.Mockito.timeout(10000).times(3))
                .sendRoleChangeMessage(any(), eq("app-oid"), eq(Set.of()), any(), any());
        assertThat(jdbc.queryForObject("SELECT last_sync_successful FROM user_profile WHERE id = ?",
                Boolean.class, PROFILE_ID)).isFalse();
    }

    @Test
    void staleDeliveryCannotMarkNewerProfileMutationSuccessful() {
        jdbc.update("UPDATE app_role SET legacy_sync = TRUE WHERE id = ?", ROLE_ID);
        var outcome = service.remove(new RemoveAppRolesCommand(PROFILE_ID, null, Set.of(ROLE_ID)), actor());
        jdbc.update("""
                UPDATE user_profile SET last_modified_date = last_modified_date + INTERVAL '1 second'
                WHERE id = ?
                """, PROFILE_ID);

        assertThat(roleChangePersistence.markSuccessful(outcome.ccmsRoleChange(), "actor-oid")).isFalse();
        assertThat(jdbc.queryForObject("SELECT last_sync_successful FROM user_profile WHERE id = ?",
                Boolean.class, PROFILE_ID)).isFalse();
    }

    private void awaitSyncFlag(boolean expected) throws InterruptedException {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(10);
        while (System.nanoTime() < deadline) {
            Boolean actual = jdbc.queryForObject("SELECT last_sync_successful FROM user_profile WHERE id = ?",
                    Boolean.class, PROFILE_ID);
            if (Boolean.valueOf(expected).equals(actual)) {
                return;
            }
            Thread.sleep(25);
        }
        throw new AssertionError("CCMS sync flag did not reach expected value");
    }

    @Test
    void roleMutationWaitsForAccountLockBeforeInspectingAndUpdatingTheProfile() throws Exception {
        CountDownLatch accountLocked = new CountDownLatch(1);
        CountDownLatch releaseAccount = new CountDownLatch(1);
        CountDownLatch mutationStarted = new CountDownLatch(1);
        ExecutorService executor = Executors.newFixedThreadPool(2);
        try {
            final Future<?> lockOwner = executor.submit(() -> new TransactionTemplate(transactionManager)
                    .executeWithoutResult(status -> {
                        users.findByIdForUpdate(ACCOUNT_ID).orElseThrow();
                        accountLocked.countDown();
                        await(releaseAccount);
                    }));
            assertThat(accountLocked.await(10, TimeUnit.SECONDS)).isTrue();

            Future<?> mutation = executor.submit(() -> {
                mutationStarted.countDown();
                service.assign(new AssignAppRolesCommand(PROFILE_ID, Set.of(ROLE_ID)), actor());
            });
            assertThat(mutationStarted.await(10, TimeUnit.SECONDS)).isTrue();
            awaitWaitingOnLock();
            assertThat(mutation.isDone()).isFalse();
            releaseAccount.countDown();
            lockOwner.get(10, TimeUnit.SECONDS);
            mutation.get(10, TimeUnit.SECONDS);
            assertThat(jdbc.queryForObject(
                    "SELECT count(*) FROM user_profile_app_role WHERE user_profile_id = ? AND app_role_id = ?",
                    Integer.class, PROFILE_ID, ROLE_ID)).isEqualTo(1);
        } finally {
            releaseAccount.countDown();
            executor.shutdownNow();
        }
    }

    private void awaitWaitingOnLock() throws InterruptedException {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(15);
        while (System.nanoTime() < deadline) {
            Integer waiting = jdbc.queryForObject(
                    "SELECT count(*) FROM pg_stat_activity WHERE wait_event_type = 'Lock' AND pid <> pg_backend_pid()",
                    Integer.class);
            if (waiting != null && waiting > 0) {
                return;
            }
            Thread.sleep(25);
        }
        throw new AssertionError("Role mutation did not wait for the account lock");
    }

    private static void await(CountDownLatch latch) {
        try {
            assertThat(latch.await(20, TimeUnit.SECONDS)).isTrue();
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException(ex);
        }
    }

    private static AuthenticatedEntraUser actor() {
        return actorWithRole(UUID.randomUUID());
    }

    private static AuthenticatedEntraUser actorWithRole(UUID roleId) {
        return actorWithRoleAndPermissions(roleId,
                Permission.ASSIGN_INTERNAL_USER_ROLES, Permission.REMOVE_INTERNAL_USER_ROLES);
    }

    private static AuthenticatedEntraUser actorWithPermissions(Permission... permissions) {
        return actorWithRoleAndPermissions(UUID.randomUUID(), permissions);
    }

    private static AuthenticatedEntraUser actorWithRoleAndPermissions(UUID roleId, Permission... permissions) {
        AuthenticatedAppRole role = new AuthenticatedAppRole(roleId, "Admin", 0, "ADMIN",
                false, null, null, "Admin", true, null,
                Set.of(permissions));
        AuthenticatedUserProfile profile = AuthenticatedUserProfile.builder()
                .id(UUID.randomUUID()).activeProfile(true).userType(UserType.INTERNAL).appRoles(Set.of(role)).build();
        return AuthenticatedEntraUser.builder().id(UUID.randomUUID()).entraOid("actor-oid")
                .activeProfile(profile).build();
    }

    @Configuration(proxyBeanMethods = false)
    @EnableTransactionManagement(proxyTargetClass = true)
    @EnableAsync
    @EnableJpaRepositories(basePackageClasses = {
        EntraUserCommandRepository.class, UserProfileCommandRepository.class,
        AppCommandRepository.class, AppRoleCommandRepository.class, RoleAssignmentCommandRepository.class})
    @Import({AppRoleMutationService.class, AppRoleMutationValidator.class,
        TechServicesRoleGroupUpdater.class, AppRoleMutationMapper.class, RoleManagementPermissionPolicy.class,
        CcmsSyncProfileMapper.class, CcmsRoleChangePersistenceService.class, CcmsRoleChangeDeliveryService.class,
        RoleMutationCompletionService.class, RemoveAppRolesHandler.class, RoleManagementPolicyInputResolver.class})
    static class Config {
        @Bean
        DataSource dataSource() {
            PGSimpleDataSource dataSource = new PGSimpleDataSource();
            dataSource.setURL(POSTGRES.getJdbcUrl());
            dataSource.setUser(POSTGRES.getUsername());
            dataSource.setPassword(POSTGRES.getPassword());
            return dataSource;
        }

        @Bean
        LocalContainerEntityManagerFactoryBean entityManagerFactory(DataSource dataSource) {
            LocalContainerEntityManagerFactoryBean factory = new LocalContainerEntityManagerFactoryBean();
            factory.setDataSource(dataSource);
            factory.setPackagesToScan(EntraUser.class.getPackageName());
            factory.setJpaVendorAdapter(new HibernateJpaVendorAdapter());
            factory.setJpaPropertyMap(Map.of("hibernate.hbm2ddl.auto", "none"));
            return factory;
        }

        @Bean
        jakarta.persistence.EntityManager entityManager(
                jakarta.persistence.EntityManagerFactory factory) {
            return SharedEntityManagerCreator.createSharedEntityManager(factory);
        }

        @Bean
        PlatformTransactionManager transactionManager(jakarta.persistence.EntityManagerFactory factory) {
            return new JpaTransactionManager(factory);
        }

        @Bean
        JdbcTemplate jdbcTemplate(DataSource dataSource) {
            return new JdbcTemplate(dataSource);
        }

        @Bean
        TechServicesClient techServicesClient() {
            return mock(TechServicesClient.class);
        }

        @Bean
        CcmsSyncSender ccmsSyncSender() {
            return mock(CcmsSyncSender.class);
        }

        @Bean
        SqsClientRegistry sqsClientRegistry() {
            return mock(SqsClientRegistry.class);
        }

        @Bean("ccmsRoleSyncClock")
        Clock clock() {
            return Clock.systemUTC();
        }

        @Bean("ccmsRoleSyncRetry")
        RetryOperations retry() {
            return RetryTemplate.builder().maxAttempts(3).noBackoff().retryOn(CcmsSyncException.class).build();
        }

        @Bean("ccmsRoleSyncExecutor")
        ThreadPoolTaskExecutor executor() {
            ThreadPoolTaskExecutor executor = new ThreadPoolTaskExecutor();
            executor.setCorePoolSize(1);
            executor.setMaxPoolSize(1);
            executor.setQueueCapacity(10);
            return executor;
        }
    }
}
