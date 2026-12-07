package uk.gov.justice.laa.datauserapi.application.query.mapper;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.Map;
import java.util.UUID;

import javax.sql.DataSource;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.postgresql.ds.PGSimpleDataSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.jpa.repository.config.EnableJpaRepositories;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.orm.jpa.JpaTransactionManager;
import org.springframework.orm.jpa.LocalContainerEntityManagerFactoryBean;
import org.springframework.orm.jpa.vendor.HibernateJpaVendorAdapter;
import org.springframework.test.context.junit.jupiter.SpringJUnitConfig;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.EnableTransactionManagement;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import jakarta.persistence.EntityManagerFactory;
import uk.gov.justice.laa.datauserapi.application.query.shared.repository.EntraUserQueryRepository;
import uk.gov.justice.laa.datauserapi.contracts.dto.UserSearchCriteria;
import uk.gov.justice.laa.datauserapi.entity.EntraUser;
import uk.gov.justice.laa.datauserapi.security.opa.usersearch.UcastNode;
import uk.gov.justice.laa.datauserapi.security.opa.usersearch.UserSearchVisibilityFilter;

/**
 * Database-backed test of {@link UserSearchSpecificationMapper} combined with
 * {@link EntraUserQueryRepository#findAll}, exercising the visibility {@link UcastNode} shapes
 * that OPA's {@code filters.user_search_include} compile rule is empirically known to emit
 * (verified separately via {@code opa test} and the live Compile API), without requiring a
 * running OPA instance for this test.
 */
@SpringJUnitConfig(UserSearchSpecificationMapperIntegrationTest.Config.class)
@Testcontainers
class UserSearchSpecificationMapperIntegrationTest {

    @Container
    @SuppressWarnings("resource")
    static final PostgreSQLContainer<?> POSTGRES = new PostgreSQLContainer<>("postgres:17-alpine")
            .withInitScript("silas-status-refresh-schema.sql");

    private static final UUID FIRM_A = new UUID(0, 1);
    private static final UUID FIRM_B = new UUID(0, 2);
    private static final UUID INTERNAL_USER = new UUID(0, 10);
    private static final UUID EXTERNAL_FIRM_A_USER = new UUID(0, 11);
    private static final UUID EXTERNAL_FIRM_B_USER = new UUID(0, 12);
    private static final UUID PROFILE_LESS_USER = new UUID(0, 13);
    private static final UUID MULTI_FIRM_EXTERNAL_FIRM_A_USER = new UUID(0, 14);

    @Autowired
    private EntraUserQueryRepository repository;
    @Autowired
    private JdbcTemplate jdbc;

    private final UserSearchSpecificationMapper mapper = new UserSearchSpecificationMapper();

    @BeforeEach
    void seed() {
        jdbc.execute("TRUNCATE entra_user, user_profile, firm CASCADE");
        jdbc.update("INSERT INTO firm (id, name, code, type, enabled) VALUES (?, 'Firm A', 'FA', 'LEGAL_SERVICES_PROVIDER', TRUE)", FIRM_A);
        jdbc.update("INSERT INTO firm (id, name, code, type, enabled) VALUES (?, 'Firm B', 'FB', 'LEGAL_SERVICES_PROVIDER', TRUE)", FIRM_B);

        insertUser(INTERNAL_USER, "internal", false);
        insertProfile(INTERNAL_USER, "INTERNAL", null);

        insertUser(EXTERNAL_FIRM_A_USER, "externalA", false);
        insertProfile(EXTERNAL_FIRM_A_USER, "EXTERNAL", FIRM_A);

        insertUser(EXTERNAL_FIRM_B_USER, "externalB", false);
        insertProfile(EXTERNAL_FIRM_B_USER, "EXTERNAL", FIRM_B);

        insertUser(PROFILE_LESS_USER, "profileless", false);

        insertUser(MULTI_FIRM_EXTERNAL_FIRM_A_USER, "multiFirm", true);
        insertProfile(MULTI_FIRM_EXTERNAL_FIRM_A_USER, "EXTERNAL", FIRM_A);
    }

    @Test
    void internalActorWithoutExternalPermissionSeesOnlyInternalRows() {
        UserSearchVisibilityFilter visibility =
                new UserSearchVisibilityFilter.Conditional(new UcastNode.Field("row.user_type", "eq", "INTERNAL"));

        Page<EntraUser> result = search(visibility);

        assertThat(result.getContent()).extracting(EntraUser::getId).containsExactly(INTERNAL_USER);
    }

    @Test
    void externalActorSeesOnlyOwnFirmRows() {
        UserSearchVisibilityFilter visibility =
                new UserSearchVisibilityFilter.Conditional(new UcastNode.Field("row.firm_id", "eq", FIRM_A.toString()));

        Page<EntraUser> result = search(visibility);

        assertThat(result.getContent()).extracting(EntraUser::getId)
                .containsExactlyInAnyOrder(EXTERNAL_FIRM_A_USER, MULTI_FIRM_EXTERNAL_FIRM_A_USER);
    }

    @Test
    void internalActorWithOnlyExternalPermissionExcludesSingleFirmInternalRows() {
        UserSearchVisibilityFilter visibility = new UserSearchVisibilityFilter.Conditional(new UcastNode.Compound("or", List.of(
                new UcastNode.Field("row.multi_firm_user", "eq", true),
                new UcastNode.Field("row.has_profile", "eq", false),
                new UcastNode.Field("row.user_type", "eq", "EXTERNAL"))));

        Page<EntraUser> result = search(visibility);

        assertThat(result.getContent()).extracting(EntraUser::getId).containsExactlyInAnyOrder(
                EXTERNAL_FIRM_A_USER, EXTERNAL_FIRM_B_USER, PROFILE_LESS_USER, MULTI_FIRM_EXTERNAL_FIRM_A_USER);
    }

    @Test
    void internalActorWithBothPermissionsSeesEveryRow() {
        UserSearchVisibilityFilter visibility = new UserSearchVisibilityFilter.Conditional(new UcastNode.Compound("or", List.of(
                new UcastNode.Field("row.user_type", "eq", "INTERNAL"),
                new UcastNode.Field("row.multi_firm_user", "eq", true),
                new UcastNode.Field("row.has_profile", "eq", false),
                new UcastNode.Field("row.user_type", "eq", "EXTERNAL"))));

        Page<EntraUser> result = search(visibility);

        assertThat(result.getContent()).extracting(EntraUser::getId).containsExactlyInAnyOrder(
                INTERNAL_USER, EXTERNAL_FIRM_A_USER, EXTERNAL_FIRM_B_USER, PROFILE_LESS_USER, MULTI_FIRM_EXTERNAL_FIRM_A_USER);
    }

    @Test
    void allowAllAppliesNoVisibilityPredicateAndBusinessFiltersStillApply() {
        UserSearchCriteria criteria = criteria("FA");

        Page<EntraUser> result = repository.findAll(mapper.specification(criteria, new UserSearchVisibilityFilter.AllowAll()),
                PageRequest.of(0, 100));

        assertThat(result.getContent()).extracting(EntraUser::getId)
                .containsExactlyInAnyOrder(EXTERNAL_FIRM_A_USER, MULTI_FIRM_EXTERNAL_FIRM_A_USER);
    }

    private Page<EntraUser> search(UserSearchVisibilityFilter visibility) {
        return repository.findAll(mapper.specification(criteria(null), visibility), PageRequest.of(0, 100));
    }

    private UserSearchCriteria criteria(String firmCode) {
        return new UserSearchCriteria(null, null, null, null, null, null, firmCode, null, null, null,
                null, null, null, null, null, null, null, null);
    }

    private void insertUser(UUID id, String name, boolean multiFirmUser) {
        jdbc.update("""
            INSERT INTO entra_user (id, entra_oid, first_name, last_name, email, status, enabled, multi_firm_user)
            VALUES (?, ?, ?, 'Last', ?, 'ACTIVE', TRUE, ?)
            """, id, id.toString(), name, name + "@example.test", multiFirmUser);
    }

    private void insertProfile(UUID userId, String userType, UUID firmId) {
        jdbc.update("""
            INSERT INTO user_profile (id, entra_user_id, user_type, active_profile, firm_id, silas_status)
            VALUES (?, ?, ?, TRUE, ?, 'COMPLETE')
            """, UUID.randomUUID(), userId, userType, firmId);
    }

    @Configuration
    @EnableTransactionManagement
    @EnableJpaRepositories(basePackageClasses = EntraUserQueryRepository.class)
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
        PlatformTransactionManager transactionManager(EntityManagerFactory factory) {
            return new JpaTransactionManager(factory);
        }

        @Bean
        JdbcTemplate jdbcTemplate(DataSource dataSource) {
            return new JdbcTemplate(dataSource);
        }
    }
}
