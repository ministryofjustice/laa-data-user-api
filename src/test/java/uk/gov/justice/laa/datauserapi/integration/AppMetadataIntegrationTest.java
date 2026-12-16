package uk.gov.justice.laa.datauserapi.integration;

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
import org.springframework.orm.jpa.vendor.HibernateJpaVendorAdapter;
import org.springframework.test.context.junit.jupiter.SpringJUnitConfig;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.EnableTransactionManagement;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import uk.gov.justice.laa.datauserapi.application.command.app.ReorderAppsCommand;
import uk.gov.justice.laa.datauserapi.application.command.app.UpdateAppCommand;
import uk.gov.justice.laa.datauserapi.application.command.model.AppOrdinal;
import uk.gov.justice.laa.datauserapi.application.command.service.AppMetadataService;
import uk.gov.justice.laa.datauserapi.application.command.shared.repository.AppCommandRepository;
import uk.gov.justice.laa.datauserapi.application.query.mapper.UserProfileAccessQueryMapper;
import uk.gov.justice.laa.datauserapi.application.query.service.AppCatalogueQueryService;
import uk.gov.justice.laa.datauserapi.application.query.shared.repository.AppCatalogueQueryRepository;
import uk.gov.justice.laa.datauserapi.contracts.domain.UserType;
import uk.gov.justice.laa.datauserapi.contracts.dto.AppView;
import uk.gov.justice.laa.datauserapi.contracts.response.CommandResult;
import uk.gov.justice.laa.datauserapi.dto.AuthenticatedAppRole;
import uk.gov.justice.laa.datauserapi.dto.AuthenticatedEntraUser;
import uk.gov.justice.laa.datauserapi.dto.AuthenticatedUserProfile;
import uk.gov.justice.laa.datauserapi.entity.EntraUser;
import uk.gov.justice.laa.datauserapi.exception.AppNotFoundException;
import uk.gov.justice.laa.datauserapi.exception.InvalidRequestException;
import uk.gov.justice.laa.datauserapi.model.Permission;

import javax.sql.DataSource;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Proves app metadata updates and reorders made through {@link AppMetadataService} are persisted and
 * immediately visible through the read-side catalogue query, and that rejected requests leave the
 * catalogue unchanged.
 */
@SpringJUnitConfig(AppMetadataIntegrationTest.Config.class)
@Testcontainers
class AppMetadataIntegrationTest {

    @Container
    @SuppressWarnings("resource")
    static final PostgreSQLContainer<?> POSTGRES = new PostgreSQLContainer<>("postgres:17-alpine")
            .withInitScript("silas-status-refresh-schema.sql");

    private static final UUID APP_A = new UUID(0, 30);
    private static final UUID APP_B = new UUID(0, 31);

    @Autowired
    private AppMetadataService service;
    @Autowired
    private AppCatalogueQueryService queryService;
    @Autowired
    private JdbcTemplate jdbc;

    private static final AuthenticatedEntraUser ACTOR = actor();

    @BeforeEach
    void seed() {
        jdbc.execute("TRUNCATE app, app_role CASCADE");
        insertApp(APP_A, "App A", 5, true);
        insertApp(APP_B, "App B", 10, true);
    }

    @Test
    void updateIsVisibleThroughTheCatalogueReadPath() {
        CommandResult result = service.updateApp(
                UpdateAppCommand.builder().appId(APP_A).description("Updated description").active(false).build(),
                ACTOR);

        assertThat(result.success()).isTrue();
        assertThatThrownBy(() -> queryService.getApp(APP_A)).isInstanceOf(AppNotFoundException.class);
        assertThat(jdbc.queryForMap("SELECT description, enabled FROM app WHERE id = ?", APP_A))
                .containsEntry("description", "Updated description")
                .containsEntry("enabled", false);
    }

    @Test
    void updateOfUnknownAppFailsAndMakesNoChanges() {
        Map<String, Object> before = jdbc.queryForMap("SELECT * FROM app WHERE id = ?", APP_A);

        assertThatThrownBy(() -> service.updateApp(
                UpdateAppCommand.builder().appId(UUID.randomUUID()).description("x").build(), ACTOR))
                .isInstanceOf(AppNotFoundException.class);

        assertThat(jdbc.queryForMap("SELECT * FROM app WHERE id = ?", APP_A)).isEqualTo(before);
    }

    @Test
    void reorderIsVisibleThroughTheCatalogueReadPath() {
        CommandResult result = service.reorderApps(
                ReorderAppsCommand.builder().appOrdinals(List.of(new AppOrdinal(APP_B, 0))).build(), ACTOR);

        assertThat(result.success()).isTrue();
        List<AppView> apps = queryService.getApps().items();
        assertThat(apps).extracting(AppView::name).containsExactly("App B", "App A");
    }

    @Test
    void reorderWithDuplicatePairFailsAndMakesNoChanges() {
        Map<String, Object> beforeA = jdbc.queryForMap("SELECT ordinal FROM app WHERE id = ?", APP_A);
        Map<String, Object> beforeB = jdbc.queryForMap("SELECT ordinal FROM app WHERE id = ?", APP_B);

        assertThatThrownBy(() -> service.reorderApps(ReorderAppsCommand.builder()
                .appOrdinals(List.of(new AppOrdinal(APP_A, 5), new AppOrdinal(APP_A, 5), new AppOrdinal(APP_B, 1)))
                .build(), ACTOR))
                .isInstanceOf(InvalidRequestException.class);

        assertThat(jdbc.queryForMap("SELECT ordinal FROM app WHERE id = ?", APP_A)).isEqualTo(beforeA);
        assertThat(jdbc.queryForMap("SELECT ordinal FROM app WHERE id = ?", APP_B)).isEqualTo(beforeB);
    }

    private void insertApp(UUID id, String name, int ordinal, boolean enabled) {
        jdbc.update("""
            INSERT INTO app (id, name, description, app_type, ordinal, url, enabled, entra_app_id, entra_oid,
                security_group_oid)
            VALUES (?, ?, ?, 'LAA', ?, ?, ?, ?, ?, ?)
            """, id, name, name + " description", ordinal, "https://" + id, enabled, id.toString(),
                id.toString(), id.toString());
    }

    private static AuthenticatedEntraUser actor() {
        AuthenticatedAppRole role = new AuthenticatedAppRole(UUID.randomUUID(), "Role", 1, "ROLE", false, null,
                null, "Role", true, null, Set.of(Permission.EDIT_LAA_APP_METADATA));
        AuthenticatedUserProfile profile = AuthenticatedUserProfile.builder()
                .id(UUID.randomUUID())
                .activeProfile(true)
                .userType(UserType.INTERNAL)
                .appRoles(Set.of(role))
                .build();
        return AuthenticatedEntraUser.builder().entraOid(UUID.randomUUID().toString()).activeProfile(profile).build();
    }

    @Configuration
    @EnableTransactionManagement
    @EnableJpaRepositories(basePackageClasses = {AppCommandRepository.class, AppCatalogueQueryRepository.class})
    @Import({AppMetadataService.class, AppCatalogueQueryService.class, UserProfileAccessQueryMapper.class})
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
