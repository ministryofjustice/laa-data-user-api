package uk.gov.justice.laa.datauserapi.application.query.mapper;

import jakarta.persistence.criteria.CriteriaBuilder;
import jakarta.persistence.criteria.Expression;
import jakarta.persistence.criteria.Join;
import jakarta.persistence.criteria.JoinType;
import jakarta.persistence.criteria.Order;
import jakarta.persistence.criteria.Predicate;
import jakarta.persistence.criteria.Root;
import jakarta.persistence.criteria.Subquery;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.stereotype.Component;
import uk.gov.justice.laa.datauserapi.application.query.mapper.UcastPredicateTranslator.FieldBinding;
import uk.gov.justice.laa.datauserapi.contracts.domain.UserAccountStatus;
import uk.gov.justice.laa.datauserapi.contracts.domain.UserType;
import uk.gov.justice.laa.datauserapi.contracts.dto.UserSearchCriteria;
import uk.gov.justice.laa.datauserapi.entity.AppRole;
import uk.gov.justice.laa.datauserapi.entity.EntraUser;
import uk.gov.justice.laa.datauserapi.entity.Firm;
import uk.gov.justice.laa.datauserapi.entity.UserProfile;
import uk.gov.justice.laa.datauserapi.exception.InvalidRequestException;
import uk.gov.justice.laa.datauserapi.model.AuthzRole;
import uk.gov.justice.laa.datauserapi.security.opa.usersearch.UserSearchVisibilityFilter;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * Builds the {@link Specification} for the user search query (contracts: {@link UserSearchCriteria}).
 * Row-level visibility (who may see which {@code EntraUser} rows) is supplied by OPA, already
 * resolved into a {@link UserSearchVisibilityFilter} before this mapper runs; this class only
 * translates it, alongside the caller-supplied search filters and sort order, into the
 * {@link Specification}. All joins are created once here so the visibility and search predicates
 * safely share them.
 */
@Component
public class UserSearchSpecificationMapper {

    // Public-facing sort keys accepted on sort_by, matching UserProfileSummaryView field names
    // (mirroring ProfileTrialReadMapper's PROFILE_SORT_FIELDS); never interpolate caller-supplied paths.
    // profileCount is excluded: it is a derived aggregate, not a root EntraUser column. firmName,
    // userType and silasStatus sort on the joined UserProfile/Firm, following the same joins used
    // elsewhere in this mapper; each is backed by an EnumType.STRING column so plain min/max ordering
    // matches alphabetical order, same as the untouched default of ProfileTrialReadMapper's silasStatus sort.
    private static final Set<String> SORT_FIELDS = Set.of(
            "userEntraObjectId", "email", "firstName", "lastName", "fullName",
            "accountStatus", "multiFirmUser", "mailOnly", "lastSyncedOn", "createdDate", "lastModifiedDate",
            "firmName", "userType", "silasStatus");

    private record SortDirective(String field, Sort.Direction direction) {}

    public Specification<EntraUser> specification(UserSearchCriteria criteria, UserSearchVisibilityFilter visibility) {
        List<SortDirective> sortDirectives = parseSortDirectives(criteria.sortBy());
        return (root, query, builder) -> {
            List<Predicate> predicates = new ArrayList<>();
            Join<EntraUser, UserProfile> up = root.join("userProfiles", JoinType.LEFT);
            Join<UserProfile, Firm> firm = up.join("firm", JoinType.LEFT);

            // Results are scoped to the presence of a user profile, independent of actor visibility:
            // an EntraUser with no UserProfile at all has nothing for UserProfileSummaryView to
            // describe, so it is never returned by this search, regardless of the visibility filter.
            predicates.add(builder.isNotNull(up.get("id")));

            if (visibility instanceof UserSearchVisibilityFilter.Conditional conditional) {
                // row.has_profile is deliberately not bound: filters.user_search_include no longer
                // grants visibility of profile-less rows, so OPA's compiled filter never references it.
                Map<String, FieldBinding> visibilityFields = Map.of(
                        "row.user_type", new FieldBinding(up.get("userType"), value -> UserType.valueOf((String) value)),
                        "row.firm_id", new FieldBinding(firm.get("id"), value -> UUID.fromString((String) value)),
                        "row.multi_firm_user", new FieldBinding(root.get("multiFirmUser")),
                        "row.active_profile", new FieldBinding(up.get("activeProfile")));
                predicates.add(UcastPredicateTranslator.toPredicate(conditional.query(), builder, visibilityFields));
            } else if (visibility instanceof UserSearchVisibilityFilter.DenyAll) {
                throw new IllegalStateException(
                        "UserSearchVisibilityFilter.DenyAll must be short-circuited before building a Specification");
            }

            if (criteria.user() != null && !criteria.user().isBlank()) {
                String pattern = "%" + criteria.user().toLowerCase(Locale.ROOT) + "%";
                predicates.add(builder.or(
                        builder.like(builder.lower(root.get("email")), pattern),
                        builder.like(builder.lower(builder.concat(builder.concat(root.get("firstName"), " "), root.get("lastName"))), pattern)));
            }
            if (criteria.emailQuery() != null && !criteria.emailQuery().isBlank()) {
                predicates.add(builder.like(builder.lower(root.get("email")),
                        "%" + criteria.emailQuery().toLowerCase(Locale.ROOT) + "%"));
            }
            if (criteria.firmId() != null) {
                predicates.add(builder.equal(firm.get("code"), criteria.firmId()));
            }
            if (criteria.firm() != null && !criteria.firm().isBlank()) {
                predicates.add(builder.or(
                        builder.like(builder.lower(firm.get("name")), "%" + criteria.firm().toLowerCase(Locale.ROOT) + "%"),
                        builder.like(firm.get("id").as(String.class), "%" + criteria.firm() + "%")));
            }
            if (criteria.userType() != null) {
                predicates.add(builder.equal(up.get("userType"), criteria.userType()));
            }
            if (criteria.userAccountStatus() != null) {
                predicates.add(builder.equal(root.get("userAccountStatus"), criteria.userAccountStatus()));
            }
            if (criteria.appId() != null || criteria.appEntraClientId() != null || criteria.appRoleId() != null) {
                Join<UserProfile, AppRole> ar = up.join("appRoles", JoinType.LEFT);
                predicates.add(builder.isNotNull(ar.get("id")));
                if (criteria.appId() != null) {
                    predicates.add(builder.equal(ar.get("app").get("id"), criteria.appId()));
                }
                if (criteria.appEntraClientId() != null) {
                    predicates.add(builder.equal(ar.get("app").get("entraAppId"), criteria.appEntraClientId()));
                }
                if (criteria.appRoleId() != null) {
                    predicates.add(builder.equal(ar.get("id"), criteria.appRoleId()));
                }
            }
            if (Boolean.TRUE.equals(criteria.neverActivatedFilter())) {
                predicates.add(builder.equal(root.get("userAccountStatus"), UserAccountStatus.ACTIVATION_REQUIRED));
            }
            if (Boolean.TRUE.equals(criteria.multiFirmUsersFilter())) {
                predicates.add(builder.isTrue(root.get("multiFirmUser")));
            }
            if (Boolean.TRUE.equals(criteria.firmAdminFilter())) {
                // EXISTS subquery (rather than joining appRoles at the root) avoids row duplication,
                // following the same approach as ProfileTrialReadMapper's firmAdmin filter.
                Subquery<UUID> subquery = query.subquery(UUID.class);
                Join<EntraUser, UserProfile> adminProfile = subquery.correlate(root).join("userProfiles", JoinType.INNER);
                Join<UserProfile, AppRole> adminRole = adminProfile.join("appRoles", JoinType.INNER);
                subquery.select(adminRole.get("id")).where(builder.isTrue(adminRole.get("authzRole")),
                        builder.equal(adminRole.get("name"), AuthzRole.FIRM_USER_MANAGER.getRoleName()));
                predicates.add(builder.exists(subquery));
            }

            Set<String> joinedColumnSortFields = Set.of("firmName", "userType", "silasStatus");
            boolean sortsByJoinedColumn = sortDirectives.stream().anyMatch(d -> joinedColumnSortFields.contains(d.field()));
            if (sortsByJoinedColumn) {
                // Postgres rejects "SELECT DISTINCT ... ORDER BY <joined column not in select list>";
                // group by the user's primary key instead (its own columns are then functionally
                // dependent and selectable), using an aggregate for the joined, non-dependent column.
                query.groupBy(root.get("id"));
            } else {
                query.distinct(true);
            }
            // Only the entity query (not the derived count query) accepts an ORDER BY clause; the
            // pageable passed to the repository stays unsorted so Spring Data never overwrites this.
            if (query.getResultType().equals(EntraUser.class)) {
                // Scoped separately to the active profile only (never shared with the filter/visibility
                // joins above): sorting on the whole, unrestricted userProfiles join would aggregate
                // across every firm/user type/SILAS status a multi-profile user holds, which does not
                // match the single active-profile value UserProfileSummaryView actually displays for them.
                Join<EntraUser, UserProfile> activeProfile = root.join("userProfiles", JoinType.LEFT);
                activeProfile.on(builder.isTrue(activeProfile.get("activeProfile")));
                Join<UserProfile, Firm> activeFirm = activeProfile.join("firm", JoinType.LEFT);
                query.orderBy(toCriteriaOrders(sortDirectives, root, activeProfile, activeFirm, builder));
            }
            return builder.and(predicates.toArray(Predicate[]::new));
        };
    }

    private List<SortDirective> parseSortDirectives(List<String> sortBy) {
        List<SortDirective> directives = new ArrayList<>();
        if (sortBy != null) {
            // Clients historically send the field and direction as two separate sort_by query
            // params (e.g. sort_by=fullName&sort_by=asc) rather than one "field,direction" value;
            // combine that pair into a single entry so it still validates correctly.
            if (sortBy.size() == 2 && !sortBy.get(0).contains(",")
                    && Set.of("asc", "desc").contains(sortBy.get(1).toLowerCase(Locale.ROOT))) {
                sortBy = List.of(sortBy.get(0) + "," + sortBy.get(1));
            }
            for (String value : sortBy) {
                String[] parts = value.split(",", -1);
                if (!SORT_FIELDS.contains(parts[0]) || parts.length > 2
                        || (parts.length == 2 && !Set.of("asc", "desc").contains(parts[1].toLowerCase(Locale.ROOT)))) {
                    throw new InvalidRequestException(InvalidRequestException.Reason.INVALID_USER_SORT, "Unsupported user sort");
                }
                Sort.Direction direction = parts.length == 2 ? Sort.Direction.fromString(parts[1]) : Sort.Direction.ASC;
                directives.add(new SortDirective(parts[0], direction));
            }
        }
        directives.add(new SortDirective("userEntraObjectId", Sort.Direction.ASC));
        return directives;
    }

    private static List<Order> toCriteriaOrders(List<SortDirective> directives, Root<EntraUser> root,
            Join<EntraUser, UserProfile> activeProfile, Join<UserProfile, Firm> activeFirm, CriteriaBuilder builder) {
        List<Order> orders = new ArrayList<>();
        for (SortDirective directive : directives) {
            boolean ascending = directive.direction() == Sort.Direction.ASC;
            switch (directive.field()) {
                case "userEntraObjectId" -> orders.add(toOrder(builder, ascending, root.get("entraOid")));
                case "email" -> orders.add(toOrder(builder, ascending, root.get("email")));
                case "firstName" -> orders.add(toOrder(builder, ascending, root.get("firstName")));
                case "lastName" -> orders.add(toOrder(builder, ascending, root.get("lastName")));
                case "fullName" -> {
                    orders.add(toOrder(builder, ascending, root.get("firstName")));
                    orders.add(toOrder(builder, ascending, root.get("lastName")));
                }
                case "accountStatus" -> orders.add(toOrder(builder, ascending, root.get("userAccountStatus")));
                case "multiFirmUser" -> orders.add(toOrder(builder, ascending, root.get("multiFirmUser")));
                case "mailOnly" -> orders.add(toOrder(builder, ascending, root.get("mailOnly")));
                case "lastSyncedOn" -> orders.add(toOrder(builder, ascending, root.get("lastSyncedOn")));
                case "createdDate" -> orders.add(toOrder(builder, ascending, root.get("createdDate")));
                case "lastModifiedDate" -> orders.add(toOrder(builder, ascending, root.get("lastModified")));
                case "firmName" -> orders.add(toOrder(builder, ascending, builder.min(activeFirm.get("name"))));
                // External single-firm users first, then external multi-firm users, then internal
                // users (mirrors ProfileTrialReadMapper's userTypeRank); profile-less rows are
                // excluded from this search entirely, so no "no profile" case is needed here.
                case "userType" -> orders.add(toOrder(builder, ascending, builder.min(userTypeRank(activeProfile, root, builder))));
                case "silasStatus" -> orders.add(toOrder(builder, ascending, builder.min(activeProfile.get("silasStatus"))));
                default -> throw new InvalidRequestException(
                        InvalidRequestException.Reason.INVALID_USER_SORT, "Unsupported user sort");
            }
        }
        return orders;
    }

    private static Order toOrder(CriteriaBuilder builder, boolean ascending, Expression<?> expression) {
        return ascending ? builder.asc(expression) : builder.desc(expression);
    }

    private static Expression<Integer> userTypeRank(
            Join<EntraUser, UserProfile> activeProfile, Root<EntraUser> root, CriteriaBuilder builder) {
        return builder.<Integer>selectCase()
                .when(builder.and(builder.equal(activeProfile.get("userType"), UserType.EXTERNAL),
                        builder.isFalse(root.get("multiFirmUser"))), 0)
                .when(builder.and(builder.equal(activeProfile.get("userType"), UserType.EXTERNAL),
                        builder.isTrue(root.get("multiFirmUser"))), 1)
                .otherwise(2);
    }
}
