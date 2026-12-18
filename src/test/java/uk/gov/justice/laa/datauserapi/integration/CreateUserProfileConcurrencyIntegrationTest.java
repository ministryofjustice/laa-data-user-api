package uk.gov.justice.laa.datauserapi.integration;

import jakarta.persistence.EntityManager;
import jakarta.persistence.EntityManagerFactory;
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
import org.springframework.orm.jpa.LocalContainerEntityManagerFactoryBean;
import org.springframework.orm.jpa.SharedEntityManagerCreator;
import org.springframework.orm.jpa.vendor.HibernateJpaVendorAdapter;
import org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity;
import org.springframework.test.context.junit.jupiter.SpringJUnitConfig;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.EnableTransactionManagement;
import org.springframework.transaction.support.TransactionTemplate;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import uk.gov.justice.laa.datauserapi.application.command.handler.CreateUserProfileHandler;
import uk.gov.justice.laa.datauserapi.application.command.policy.CreateUserProfileAuthorizationPolicy;
import uk.gov.justice.laa.datauserapi.application.command.policy.CreateUserProfileRoleAssignmentPolicy;
import uk.gov.justice.laa.datauserapi.application.command.service.CreateUserProfileRoleAssignmentPolicyInputResolver;
import uk.gov.justice.laa.datauserapi.application.command.service.SilasStatusRefreshBatchService;
import uk.gov.justice.laa.datauserapi.application.command.service.CreateUserProfilePersistenceService;
import uk.gov.justice.laa.datauserapi.application.command.service.CreateUserProfileService;
import uk.gov.justice.laa.datauserapi.application.command.shared.repository.EntraUserCommandRepository;
import uk.gov.justice.laa.datauserapi.application.command.userprofile.CreateUserProfileCommand;
import uk.gov.justice.laa.datauserapi.client.ts.TechServicesClient;
import uk.gov.justice.laa.datauserapi.contracts.domain.UserType;
import uk.gov.justice.laa.datauserapi.contracts.response.CreateUserProfileResponse;
import uk.gov.justice.laa.datauserapi.dto.AuthenticatedAppRole;
import uk.gov.justice.laa.datauserapi.dto.AuthenticatedEntraUser;
import uk.gov.justice.laa.datauserapi.dto.AuthenticatedUserProfile;
import uk.gov.justice.laa.datauserapi.entity.EntraUser;
import uk.gov.justice.laa.datauserapi.exception.UserProfileCreationConflictException;
import uk.gov.justice.laa.datauserapi.model.Permission;
import uk.gov.justice.laa.datauserapi.security.rbac.RbacMethodSecurityConfig;

import javax.sql.DataSource;
import java.util.Map;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;

@SpringJUnitConfig(CreateUserProfileConcurrencyIntegrationTest.Config.class)
@Testcontainers
class CreateUserProfileConcurrencyIntegrationTest {

    @Container
    @SuppressWarnings("resource")
    static final PostgreSQLContainer<?> POSTGRES = new PostgreSQLContainer<>("postgres:17-alpine")
            .withInitScript("silas-status-refresh-schema.sql");

    private static final UUID USER_ID = new UUID(0, 100);
    private static final UUID USER_OID = new UUID(0, 101);
    private static final UUID FIRM_ID = new UUID(0, 102);
    private static final String ACTOR_OID = UUID.randomUUID().toString();

    @Autowired private JdbcTemplate jdbc;
    @Autowired private PlatformTransactionManager transactionManager;
    @Autowired private CreateUserProfileHandler handler;
    @Autowired private CreateUserProfilePersistenceService persistenceService;

    @BeforeEach
    void seed() {
        jdbc.execute("TRUNCATE entra_user, user_profile, firm CASCADE");
        jdbc.update("""
                INSERT INTO entra_user (id, entra_oid, first_name, last_name, email, status, enabled,
                    invitation_status, multi_firm_user)
                VALUES (?, ?, 'First', 'Last', 'user@example.test', 'ACTIVE', TRUE, 'VERIFICATION_SUCCESS', TRUE)
                """, USER_ID, USER_OID.toString());
        jdbc.update("""
                INSERT INTO firm (id, name, code, type, enabled)
                VALUES (?, 'Firm', 'F1', 'LEGAL_SERVICES_PROVIDER', TRUE)
                """, FIRM_ID);
    }

    @Test
    void concurrentRequestsSerializeOnUserLockAndOnlyCreateOneProfile() throws Exception {
        CountDownLatch firstHandled = new CountDownLatch(1);
        CountDownLatch releaseFirst = new CountDownLatch(1);
        ExecutorService executor = Executors.newFixedThreadPool(2);
        try {
            Future<CreateUserProfileResponse> first = executor.submit(() ->
                    new TransactionTemplate(transactionManager).execute(status -> {
                        CreateUserProfileResponse result = persistenceService.createProfile(command(), ACTOR_OID);
                        firstHandled.countDown();
                        await(releaseFirst);
                        return result;
                    }));
            Future<CreateUserProfileResponse> second = executor.submit(() -> {
                await(firstHandled);
                return handler.handle(command(), actor());
            });

            try {
                awaitWaitingOnLock();
            } finally {
                releaseFirst.countDown();
            }

            assertThat(first.get(30, TimeUnit.SECONDS).success()).isTrue();
            assertThatThrownBy(() -> second.get(30, TimeUnit.SECONDS))
                    .hasCauseInstanceOf(UserProfileCreationConflictException.class);
            assertThat(jdbc.queryForObject("SELECT count(*) FROM user_profile WHERE entra_user_id = ?",
                    Integer.class, USER_ID)).isEqualTo(1);
        } finally {
            releaseFirst.countDown();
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
        throw new AssertionError("Second profile creation did not wait for the user lock");
    }

    private static void await(CountDownLatch latch) {
        try {
            assertThat(latch.await(20, TimeUnit.SECONDS)).isTrue();
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException(ex);
        }
    }

    private static CreateUserProfileCommand command() {
        return new CreateUserProfileCommand(USER_OID, FIRM_ID, false, List.of(), List.of());
    }

    private static AuthenticatedEntraUser actor() {
        AuthenticatedAppRole appRole = new AuthenticatedAppRole(UUID.randomUUID(), "delegate", 0, "delegate",
                false, null, null, "delegate", true, null,
                Set.of(Permission.DELEGATE_EXTERNAL_USER_ACCESS_INTERNAL));
        AuthenticatedUserProfile profile = AuthenticatedUserProfile.builder()
                .id(UUID.randomUUID())
                .activeProfile(true)
                .userType(UserType.INTERNAL)
                .appRoles(Set.of(appRole))
                .build();
        return AuthenticatedEntraUser.builder()
                .id(UUID.randomUUID())
                .entraOid(UUID.randomUUID().toString())
                .activeProfile(profile)
                .userProfiles(Set.of(profile))
                .build();
    }

    @Configuration(proxyBeanMethods = false)
    @EnableMethodSecurity(proxyTargetClass = true)
    @EnableTransactionManagement(proxyTargetClass = true)
    @EnableJpaRepositories(basePackageClasses = EntraUserCommandRepository.class)
    @Import({RbacMethodSecurityConfig.class, CreateUserProfileHandler.class, CreateUserProfileService.class,
        CreateUserProfilePersistenceService.class, SilasStatusRefreshBatchService.class,
        CreateUserProfileAuthorizationPolicy.class,
        CreateUserProfileRoleAssignmentPolicy.class, CreateUserProfileRoleAssignmentPolicyInputResolver.class})
    static class Config {
        @Bean
        TechServicesClient techServicesClient() {
            return mock(TechServicesClient.class);
        }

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
        EntityManager entityManager(EntityManagerFactory factory) {
            return SharedEntityManagerCreator.createSharedEntityManager(factory);
        }

        @Bean
        PlatformTransactionManager transactionManager(EntityManagerFactory factory) {
            return new JpaTransactionManager(factory);
        }

        @Bean
        JdbcTemplate jdbcTemplate(DataSource dataSource) {
            return new JdbcTemplate(dataSource);
        }
    }
}
