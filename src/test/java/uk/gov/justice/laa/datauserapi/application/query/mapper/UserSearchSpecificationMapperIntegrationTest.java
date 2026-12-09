package uk.gov.justice.laa.datauserapi.application.query.mapper;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowable;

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
import uk.gov.justice.laa.datauserapi.exception.InvalidRequestException;
import uk.gov.justice.laa.datauserapi.model.AuthzRole;
import uk.gov.justice.laa.datauserapi.security.opa.usersearch.UcastNode;
import uk.gov.justice.laa.datauserapi.security.opa.usersearch.UserSearchVisibilityFilter;
import uk.gov.justice.laa.datauserapi.security.opa.usersearch.UserSearchJavaVisibilityPolicy;
import uk.gov.justice.laa.datauserapi.security.opa.usersearch.UserSearchVisibilityActor;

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
    private final UserSearchJavaVisibilityPolicy javaVisibilityPolicy = new UserSearchJavaVisibilityPolicy();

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
        // A second, inactive profile under a different firm/user type/status: sorting must use only
        // the active profile above (matching what UserProfileSummaryView displays for this user), not
        // this one, otherwise a multi-profile user's position would not reflect their displayed values.
        // Keep userType EXTERNAL (matching the active profile) so this fixture doesn't also satisfy
        // user_type == INTERNAL visibility predicates used by other tests in this class.
        insertInactiveProfile(MULTI_FIRM_EXTERNAL_FIRM_A_USER, "EXTERNAL", FIRM_B, "ACTIVATION_REQUIRED");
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
        UUID internalInFirm = new UUID(0, 15);
        UUID multiFirmOtherFirm = new UUID(0, 16);
        insertUser(internalInFirm, "internalInFirm", true);
        insertProfile(internalInFirm, "INTERNAL", FIRM_A);
        insertUser(multiFirmOtherFirm, "multiFirmOtherFirm", true);
        insertProfile(multiFirmOtherFirm, "EXTERNAL", FIRM_B);
        UserSearchVisibilityFilter visibility = externalVisibility(FIRM_A);

        Page<EntraUser> result = search(visibility);

        assertThat(result.getContent()).extracting(EntraUser::getId)
                .containsExactlyInAnyOrder(EXTERNAL_FIRM_A_USER, MULTI_FIRM_EXTERNAL_FIRM_A_USER);
    }

    @Test
    void externalActorCannotSeeMultiFirmUserWithInactiveProfileInOwnFirm() {
        UserSearchVisibilityFilter visibility = javaVisibilityPolicy.resolve(
                new UserSearchVisibilityActor(false, true, false, true, FIRM_B));

        Page<EntraUser> result = search(visibility);

        assertThat(result.getContent()).extracting(EntraUser::getId).containsExactly(EXTERNAL_FIRM_B_USER);
        assertThat(result.getTotalElements()).isEqualTo(1);
    }

    @Test
    void javaVisibilityPolicyAllowsExternalActorToSeeOwnFirmIncludingActiveMultiFirmProfile() {
        UserSearchVisibilityFilter visibility = javaVisibilityPolicy.resolve(
                new UserSearchVisibilityActor(false, true, false, true, FIRM_A));

        assertThat(search(visibility).getContent()).extracting(EntraUser::getId)
                .containsExactlyInAnyOrder(EXTERNAL_FIRM_A_USER, MULTI_FIRM_EXTERNAL_FIRM_A_USER);
    }

    @Test
    void switchingMultiFirmActiveProfileChangesFirmVisibility() {
        jdbc.update("UPDATE user_profile SET active_profile = FALSE WHERE entra_user_id = ?", MULTI_FIRM_EXTERNAL_FIRM_A_USER);
        jdbc.update("UPDATE user_profile SET active_profile = TRUE WHERE entra_user_id = ? AND firm_id = ?",
                MULTI_FIRM_EXTERNAL_FIRM_A_USER, FIRM_B);

        assertThat(search(javaVisibilityPolicy.resolve(
                new UserSearchVisibilityActor(false, true, false, true, FIRM_A))).getContent()).extracting(EntraUser::getId)
                .containsExactly(EXTERNAL_FIRM_A_USER);
        assertThat(search(javaVisibilityPolicy.resolve(
                new UserSearchVisibilityActor(false, true, false, true, FIRM_B))).getContent()).extracting(EntraUser::getId)
                .containsExactlyInAnyOrder(EXTERNAL_FIRM_B_USER, MULTI_FIRM_EXTERNAL_FIRM_A_USER);
    }

    @Test
    void javaVisibilityPolicyAllowsInternalActorWithBothViewPermissionsToSeeAllProfiles() {
        UserSearchVisibilityFilter visibility = javaVisibilityPolicy.resolve(
                new UserSearchVisibilityActor(true, false, true, true, null));

        assertThat(search(visibility).getContent()).extracting(EntraUser::getId)
                .containsExactlyInAnyOrder(INTERNAL_USER, EXTERNAL_FIRM_A_USER,
                        EXTERNAL_FIRM_B_USER, MULTI_FIRM_EXTERNAL_FIRM_A_USER);
    }

    @Test
    void javaVisibilityPolicyDeniesExternalActorWithoutFirm() {
        UserSearchVisibilityFilter visibility = javaVisibilityPolicy.resolve(
                new UserSearchVisibilityActor(false, true, false, true, null));

        assertThat(visibility).isInstanceOf(UserSearchVisibilityFilter.DenyAll.class);
    }

    @Test
    void externalActorCannotSeeMultiFirmUserWithoutActiveProfile() {
        jdbc.update("UPDATE user_profile SET active_profile = FALSE WHERE entra_user_id = ?", MULTI_FIRM_EXTERNAL_FIRM_A_USER);

        assertThat(search(externalVisibility(FIRM_A)).getContent()).extracting(EntraUser::getId)
                .containsExactly(EXTERNAL_FIRM_A_USER);
        assertThat(search(externalVisibility(FIRM_B)).getContent()).extracting(EntraUser::getId)
                .containsExactly(EXTERNAL_FIRM_B_USER);
    }

    @Test
    void internalActorWithOnlyExternalPermissionExcludesInternalRowsIncludingMultiFirm() {
        UUID multiFirmInternal = new UUID(0, 15);
        insertUser(multiFirmInternal, "multiFirmInternal", true);
        insertProfile(multiFirmInternal, "INTERNAL", null);
        UserSearchVisibilityFilter visibility =
                new UserSearchVisibilityFilter.Conditional(new UcastNode.Field("row.user_type", "eq", "EXTERNAL"));

        Page<EntraUser> result = search(visibility);

        assertThat(result.getContent()).extracting(EntraUser::getId).containsExactlyInAnyOrder(
                EXTERNAL_FIRM_A_USER, EXTERNAL_FIRM_B_USER, MULTI_FIRM_EXTERNAL_FIRM_A_USER);
    }

    @Test
    void internalActorWithBothPermissionsSeesEveryRowThatHasProfile() {
        UserSearchVisibilityFilter visibility = new UserSearchVisibilityFilter.Conditional(new UcastNode.Compound("or", List.of(
                new UcastNode.Field("row.user_type", "eq", "INTERNAL"),
                new UcastNode.Field("row.user_type", "eq", "EXTERNAL"))));

        Page<EntraUser> result = search(visibility);

        assertThat(result.getContent()).extracting(EntraUser::getId).containsExactlyInAnyOrder(
                INTERNAL_USER, EXTERNAL_FIRM_A_USER, EXTERNAL_FIRM_B_USER, MULTI_FIRM_EXTERNAL_FIRM_A_USER);
    }

    @Test
    void allowAllAppliesNoVisibilityPredicateAndBusinessFiltersStillApply() {
        UserSearchCriteria criteria = criteria("FA");

        Page<EntraUser> result = repository.findAll(mapper.specification(criteria, new UserSearchVisibilityFilter.AllowAll()),
                PageRequest.of(0, 100));

        assertThat(result.getContent()).extracting(EntraUser::getId)
                .containsExactlyInAnyOrder(EXTERNAL_FIRM_A_USER, MULTI_FIRM_EXTERNAL_FIRM_A_USER);
    }

    @Test
    void profileLessUserIsNeverReturnedRegardlessOfVisibility() {
        // Scoped to the presence of a user profile, independent of actor visibility: even AllowAll
        // (no visibility restriction at all) must not return an EntraUser with no UserProfile.
        UserSearchCriteria criteria = criteria(null);

        Page<EntraUser> result = repository.findAll(mapper.specification(criteria, new UserSearchVisibilityFilter.AllowAll()),
                PageRequest.of(0, 100));

        assertThat(result.getContent()).extracting(EntraUser::getId).doesNotContain(PROFILE_LESS_USER);
    }

    @Test
    void multiFirmUsersFilterReturnsOnlyMultiFirmFlaggedUsers() {
        UserSearchCriteria criteria = criteriaWithFilters(true, null);

        Page<EntraUser> result = repository.findAll(mapper.specification(criteria, new UserSearchVisibilityFilter.AllowAll()),
                PageRequest.of(0, 100));

        assertThat(result.getContent()).extracting(EntraUser::getId)
                .containsExactly(MULTI_FIRM_EXTERNAL_FIRM_A_USER);
    }

    @Test
    void firmAdminFilterReturnsOnlyUsersWithFirmUserManagerRoleOnActiveProfile() {
        grantFirmUserManagerRole(EXTERNAL_FIRM_A_USER);
        UserSearchCriteria criteria = criteriaWithFilters(null, true);

        Page<EntraUser> result = repository.findAll(mapper.specification(criteria, new UserSearchVisibilityFilter.AllowAll()),
                PageRequest.of(0, 100));

        assertThat(result.getContent()).extracting(EntraUser::getId)
                .containsExactly(EXTERNAL_FIRM_A_USER);
    }

    @Test
    void fullNameSortOrdersByFirstNameThenLastName() {
        UserSearchCriteria criteria = criteria(null, List.of("fullName,asc"));

        Page<EntraUser> result = repository.findAll(mapper.specification(criteria, new UserSearchVisibilityFilter.AllowAll()),
                PageRequest.of(0, 100));

        // Profile-less users are excluded from this search entirely.
        assertThat(result.getContent()).extracting(EntraUser::getFirstName)
                .containsExactly("externalA", "externalB", "internal", "multiFirm");
    }

    @Test
    void fullNameSortAsTwoSeparateParamsOrdersByFirstNameThenLastName() {
        UserSearchCriteria criteria = criteria(null, List.of("fullName", "asc"));

        Page<EntraUser> result = repository.findAll(mapper.specification(criteria, new UserSearchVisibilityFilter.AllowAll()),
                PageRequest.of(0, 100));

        assertThat(result.getContent()).extracting(EntraUser::getFirstName)
                .containsExactly("externalA", "externalB", "internal", "multiFirm");
    }

    @Test
    void firmNameSortOrdersByJoinedFirmName() {
        UserSearchCriteria criteria = criteria(null, List.of("firmName,asc"));

        Page<EntraUser> result = repository.findAll(mapper.specification(criteria, new UserSearchVisibilityFilter.AllowAll()),
                PageRequest.of(0, 100));

        // Internal users have no joined firm (null firm name sorts first in Postgres asc); Firm A
        // before Firm B for the remaining external/multi-firm rows.
        assertThat(result.getContent()).extracting(EntraUser::getId)
                .containsSubsequence(EXTERNAL_FIRM_A_USER, EXTERNAL_FIRM_B_USER);
    }

    @Test
    void firmNameSortUsesTheActiveProfileNotAnyInactiveProfile() {
        // MULTI_FIRM_EXTERNAL_FIRM_A_USER's active profile is Firm A; its inactive profile is Firm B.
        // If sorting aggregated MIN(firmName) across every profile, its effective value would be
        // "Firm B" (alphabetically smallest), not "Firm A" as actually shown for its active profile.
        UserSearchCriteria criteria = criteria(null, List.of("firmName,desc"));

        Page<EntraUser> result = repository.findAll(mapper.specification(criteria, new UserSearchVisibilityFilter.AllowAll()),
                PageRequest.of(0, 100));

        assertThat(result.getContent()).extracting(EntraUser::getId)
                .containsSubsequence(EXTERNAL_FIRM_B_USER, EXTERNAL_FIRM_A_USER, MULTI_FIRM_EXTERNAL_FIRM_A_USER);
    }

    @Test
    void userTypeSortOrdersByBusinessPriorityNotAlphabetically() {
        UserSearchCriteria criteria = criteria(null, List.of("userType,asc"));

        Page<EntraUser> result = repository.findAll(mapper.specification(criteria, new UserSearchVisibilityFilter.AllowAll()),
                PageRequest.of(0, 100));

        // Priority 1: external, single-firm; priority 2: external, multi-firm; priority 3: internal.
        assertThat(result.getContent()).extracting(EntraUser::getId)
                .containsSubsequence(EXTERNAL_FIRM_A_USER, MULTI_FIRM_EXTERNAL_FIRM_A_USER, INTERNAL_USER);
    }

    @Test
    void silasStatusSortOrdersByActiveProfileSilasStatus() {
        // MULTI_FIRM_EXTERNAL_FIRM_A_USER's active profile is COMPLETE; its inactive profile is
        // ACTIVATION_REQUIRED, which must not influence the sort position.
        UserSearchCriteria criteria = criteria(null, List.of("silasStatus,desc"));

        Page<EntraUser> result = repository.findAll(mapper.specification(criteria, new UserSearchVisibilityFilter.AllowAll()),
                PageRequest.of(0, 100));

        assertThat(result.getContent()).hasSize(4);
        assertThat(result.getContent()).extracting(EntraUser::getId)
                .containsSubsequence(EXTERNAL_FIRM_A_USER, MULTI_FIRM_EXTERNAL_FIRM_A_USER);
    }

    @Test
    void firmNameSortDescOrdersByJoinedFirmNameDescending() {
        UserSearchCriteria criteria = criteria(null, List.of("firmName,desc"));

        Page<EntraUser> result = repository.findAll(mapper.specification(criteria, new UserSearchVisibilityFilter.AllowAll()),
                PageRequest.of(0, 100));

        assertThat(result.getContent()).extracting(EntraUser::getId)
                .containsSubsequence(EXTERNAL_FIRM_B_USER, EXTERNAL_FIRM_A_USER);
    }

    @Test
    void userTypeSortDescOrdersByBusinessPriorityReversed() {
        UserSearchCriteria criteria = criteria(null, List.of("userType,desc"));

        Page<EntraUser> result = repository.findAll(mapper.specification(criteria, new UserSearchVisibilityFilter.AllowAll()),
                PageRequest.of(0, 100));

        assertThat(result.getContent()).extracting(EntraUser::getId)
                .containsSubsequence(INTERNAL_USER, MULTI_FIRM_EXTERNAL_FIRM_A_USER, EXTERNAL_FIRM_A_USER);
    }

    @Test
    void unsupportedSortFieldThrowsInvalidRequestException() {
        UserSearchCriteria criteria = criteria(null, List.of("profileCount,asc"));

        assertThat(catchThrowable(
                        () -> mapper.specification(criteria, new UserSearchVisibilityFilter.AllowAll())))
                .isInstanceOf(InvalidRequestException.class);
    }

    private Page<EntraUser> search(UserSearchVisibilityFilter visibility) {
        return repository.findAll(mapper.specification(criteria(null), visibility), PageRequest.of(0, 100));
    }

    private UserSearchVisibilityFilter externalVisibility(UUID firmId) {
        UcastNode userType = new UcastNode.Field("row.user_type", "eq", "EXTERNAL");
        UcastNode firm = new UcastNode.Field("row.firm_id", "eq", firmId.toString());
        UcastNode singleFirm = new UcastNode.Compound("and", List.of(
                userType, firm, new UcastNode.Field("row.multi_firm_user", "eq", false)));
        UcastNode multiFirm = new UcastNode.Compound("and", List.of(
                userType, firm, new UcastNode.Field("row.multi_firm_user", "eq", true),
                new UcastNode.Field("row.active_profile", "eq", true)));
        return new UserSearchVisibilityFilter.Conditional(new UcastNode.Compound("or", List.of(singleFirm, multiFirm)));
    }

    private UserSearchCriteria criteria(String firmCode) {
        return criteria(firmCode, null);
    }

    private UserSearchCriteria criteria(String firmCode, List<String> sortBy) {
        return new UserSearchCriteria(null, null, sortBy, null, null, null, firmCode, null, null, null,
                null, null, null, null, null, null, null, null, null, null);
    }

    private UserSearchCriteria criteriaWithFilters(Boolean multiFirmUsersFilter, Boolean firmAdminFilter) {
        return new UserSearchCriteria(null, null, null, null, null, null, null, null, null, null,
                null, null, null, multiFirmUsersFilter, firmAdminFilter, null, null, null, null, null);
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

    private void insertInactiveProfile(UUID userId, String userType, UUID firmId, String silasStatus) {
        jdbc.update("""
            INSERT INTO user_profile (id, entra_user_id, user_type, active_profile, firm_id, silas_status)
            VALUES (?, ?, ?, FALSE, ?, ?)
            """, UUID.randomUUID(), userId, userType, firmId, silasStatus);
    }

    private void grantFirmUserManagerRole(UUID userId) {
        UUID appId = UUID.randomUUID();
        UUID appRoleId = UUID.randomUUID();
        UUID activeProfileId = jdbc.queryForObject(
                "SELECT id FROM user_profile WHERE entra_user_id = ? AND active_profile = TRUE", UUID.class, userId);
        jdbc.update("""
            INSERT INTO app (id, name, enabled) VALUES (?, 'App', TRUE)
            """, appId);
        jdbc.update("""
            INSERT INTO app_role (id, name, ordinal, app_id, authz_role, legacy_sync)
            VALUES (?, ?, 0, ?, TRUE, FALSE)
            """, appRoleId, AuthzRole.FIRM_USER_MANAGER.getRoleName(), appId);
        jdbc.update("INSERT INTO user_profile_app_role (user_profile_id, app_role_id) VALUES (?, ?)",
                activeProfileId, appRoleId);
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
