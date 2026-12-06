package uk.gov.justice.laa.datauserapi.application.query.mapper;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.Objects;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import jakarta.persistence.EntityManager;
import jakarta.persistence.criteria.CriteriaBuilder;
import jakarta.persistence.criteria.Expression;
import jakarta.persistence.criteria.Join;
import jakarta.persistence.criteria.JoinType;
import jakarta.persistence.criteria.Order;
import jakarta.persistence.criteria.Predicate;
import jakarta.persistence.criteria.Root;
import jakarta.persistence.criteria.Subquery;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.annotation.Isolation;
import uk.gov.justice.laa.datauserapi.exception.InvalidRequestException;
import uk.gov.justice.laa.datauserapi.application.query.profiletrial.ProfileTrialQuery;
import uk.gov.justice.laa.datauserapi.application.shared.mapper.ProfileTrialRoleViewMapper;
import uk.gov.justice.laa.datauserapi.application.query.shared.repository.ProfileTrialQueryRepository;
import uk.gov.justice.laa.datauserapi.contracts.domain.UserType;
import uk.gov.justice.laa.datauserapi.contracts.dto.PageMetadata;
import uk.gov.justice.laa.datauserapi.contracts.response.UserProfileDetailView;
import uk.gov.justice.laa.datauserapi.contracts.response.UserProfileSummaryPage;
import uk.gov.justice.laa.datauserapi.contracts.response.UserProfileSummaryView;
import uk.gov.justice.laa.datauserapi.contracts.dto.OfficeView;
import uk.gov.justice.laa.datauserapi.entity.EntraUser;
import uk.gov.justice.laa.datauserapi.entity.Firm;
import uk.gov.justice.laa.datauserapi.entity.UserProfile;
import uk.gov.justice.laa.datauserapi.entity.Office;
import uk.gov.justice.laa.datauserapi.exception.UserProfileNotFoundException;

@Component
@Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
public class ProfileTrialReadMapper {

    // Public-facing sort keys accepted on sort_by; never interpolate caller-supplied paths.
    private static final Set<String> PROFILE_SORT_FIELDS = Set.of(
            "id", "createdDate", "userType", "fullName", "firmName", "email", "silasStatus");

    private final ProfileTrialQueryRepository repository;
    private final ProfileTrialRoleViewMapper roleMapper;
    private final EntityManager entityManager;

    public ProfileTrialReadMapper(ProfileTrialQueryRepository repository, ProfileTrialRoleViewMapper roleMapper,
                                  EntityManager entityManager) {
        this.repository = repository;
        this.roleMapper = roleMapper;
        this.entityManager = entityManager;
    }

    public UserProfileSummaryPage search(ProfileTrialQuery query) {
        entityManager.clear();
        var criteria = query.criteria();
        int number = criteria.pageNumber() == null ? 0 : criteria.pageNumber();
        int size = criteria.pageSize() == null ? 20 : criteria.pageSize();
        List<SortDirective> sortDirectives = parseSortDirectives(criteria.sortBy());
        // Ordering is applied inside the specification so the userType ranking can use a CASE expression;
        // the pageable itself stays unsorted so Spring Data never overwrites that custom ORDER BY.
        var page = repository.findAll(specification(query, sortDirectives), PageRequest.of(number, size));
        Set<UUID> ids = page.stream().map(UserProfile::getId).collect(Collectors.toSet());
        var profiles = ids.isEmpty() ? List.<UserProfile>of() : repository.findDetails(ids);
        var byId = profiles.stream().collect(Collectors.toMap(UserProfile::getId, profile -> profile));
        List<UserProfileSummaryView> items = page.stream().map(value -> summary(byId.get(value.getId()))).toList();
        return new UserProfileSummaryPage(items, new PageMetadata(number, size, page.getTotalElements(), page.getTotalPages()));
    }

    private record SortDirective(String field, Sort.Direction direction) {}

    private List<SortDirective> parseSortDirectives(List<String> sortBy) {
        List<SortDirective> directives = new ArrayList<>();
        if (sortBy != null) {
            for (String value : sortBy) {
                String[] parts = value.split(",", -1);
                if (!PROFILE_SORT_FIELDS.contains(parts[0]) || parts.length > 2
                        || (parts.length == 2 && !Set.of("asc", "desc").contains(parts[1].toLowerCase(Locale.ROOT)))) {
                    throw new InvalidRequestException(
                            InvalidRequestException.Reason.INVALID_PROFILE_SORT,
                            "Unsupported profile sort");
                }
                Sort.Direction direction = parts.length == 2 ? Sort.Direction.fromString(parts[1]) : Sort.Direction.ASC;
                directives.add(new SortDirective(parts[0], direction));
            }
        }
        directives.add(new SortDirective("id", Sort.Direction.ASC));
        return directives;
    }

    public UserProfileDetailView detail(ProfileTrialQuery query) {
        entityManager.clear();
        var target = query.plan().input().target();
        UserProfile profile = repository.findDetails(Set.of(target.id())).stream()
                .filter(p -> p.getUserType() == target.userType())
                .filter(p -> Objects.equals(p.getFirm() == null ? null : p.getFirm().getId(), target.firmId()))
                .findFirst().orElseThrow(() -> new UserProfileNotFoundException(target.id()));
        repository.findOffices(Set.of(target.id()));
        var user = profile.getEntraUser();
        return new UserProfileDetailView(profile.getId(), profile.isActiveProfile(), profile.getUserType(),
                user.getEmail(), user.getFirstName() + " " + user.getLastName(),
                profile.getFirm() == null ? "" : profile.getFirm().getName(),
                profile.getFirm() == null ? "" : profile.getFirm().getId().toString(),
                user.isMultiFirmUser(), user.getUserAccountStatus(), profile.getSilasStatus(), !profile.getAppRoles().isEmpty(),
                UUID.fromString(user.getEntraOid()), profile.isUnrestrictedOfficeAccess(), profile.isLastCcmsSyncSuccessful(),
                profile.getAppRoles().stream().sorted(Comparator.comparing(role -> role.getId()))
                        .map(roleMapper::toView).toList(),
                profile.getOffices().stream().sorted(Comparator.comparing(office -> office.getId()))
                        .map(ProfileTrialReadMapper::officeView).toList());
    }

    private static OfficeView officeView(Office office) {
        var address = office.getAddress();
        return new OfficeView(office.getId().toString(), office.getFirm() == null ? null : office.getFirm().getId().toString(),
                address == null ? null : address.getPostcode(), address == null ? null : address.getAddressLine1(),
                address == null ? null : address.getAddressLine2(), address == null ? null : address.getAddressLine3(),
                address == null ? null : address.getCity());
    }

    private Specification<UserProfile> specification(ProfileTrialQuery query, List<SortDirective> sortDirectives) {
        return (root, criteriaQuery, builder) -> {
            var filters = query.plan().decision().queryFilters();
            var criteria = query.criteria();
            List<Predicate> predicates = new ArrayList<>();
            // Joined once, as LEFT, so firm-less internal profiles are never excluded by filtering or sorting.
            Join<UserProfile, Firm> firm = root.join("firm", JoinType.LEFT);
            predicates.add(root.get("userType").in(filters.userTypes()));
            if (filters.firmId() != null) {
                predicates.add(builder.equal(firm.get("id"), filters.firmId()));
            }
            if (criteria.firmId() != null) {
                predicates.add(builder.equal(firm.get("id"), criteria.firmId()));
            }
            if (criteria.userType() != null) {
                predicates.add(builder.equal(root.get("userType"), criteria.userType()));
            }
            if (criteria.status() != null) {
                predicates.add(builder.equal(root.get("silasStatus"), criteria.status()));
            }
            Join<UserProfile, EntraUser> user = root.join("entraUser", JoinType.LEFT);
            if (criteria.user() != null && !criteria.user().isBlank()) {
                String pattern = "%" + escape(criteria.user().toLowerCase(Locale.ROOT)) + "%";
                predicates.add(builder.or(builder.like(builder.lower(user.get("email")), pattern, '\\'),
                        builder.like(builder.lower(builder.concat(builder.concat(user.get("firstName"), " "), user.get("lastName"))), pattern, '\\')));
            }
            if (criteria.firm() != null && !criteria.firm().isBlank()) {
                predicates.add(builder.like(builder.lower(firm.get("name")),
                        "%" + escape(criteria.firm().toLowerCase(Locale.ROOT)) + "%", '\\'));
            }
            if (Boolean.TRUE.equals(criteria.multiFirm())) {
                predicates.add(builder.isTrue(user.get("multiFirmUser")));
            }
            // appRoles and offices are many-to-many; filtering via EXISTS subqueries (rather than joining
            // at the root and calling distinct()) avoids row duplication without needing DISTINCT, which
            // Postgres otherwise rejects when ORDER BY references columns absent from the SELECT list.
            if (criteria.appId() != null || criteria.appRoleId() != null) {
                Subquery<UUID> subquery = criteriaQuery.subquery(UUID.class);
                var role = subquery.correlate(root).join("appRoles", JoinType.INNER);
                List<Predicate> rolePredicates = new ArrayList<>();
                if (criteria.appId() != null) {
                    rolePredicates.add(builder.equal(role.get("app").get("entraAppId"), criteria.appId().toString()));
                }
                if (criteria.appRoleId() != null) {
                    rolePredicates.add(builder.equal(role.get("id"), criteria.appRoleId()));
                }
                subquery.select(role.get("id")).where(rolePredicates.toArray(Predicate[]::new));
                predicates.add(builder.exists(subquery));
            }
            if (Boolean.TRUE.equals(criteria.firmAdmin())) {
                Subquery<UUID> subquery = criteriaQuery.subquery(UUID.class);
                var adminRole = subquery.correlate(root).join("appRoles", JoinType.INNER);
                subquery.select(adminRole.get("id")).where(builder.isTrue(adminRole.get("authzRole")),
                        builder.equal(adminRole.get("name"),
                                uk.gov.justice.laa.datauserapi.model.AuthzRole.FIRM_USER_MANAGER.getRoleName()));
                predicates.add(builder.exists(subquery));
            }
            if (criteria.officeId() != null) {
                Subquery<UUID> subquery = criteriaQuery.subquery(UUID.class);
                var office = subquery.correlate(root).join("offices", JoinType.INNER);
                subquery.select(office.get("id")).where(builder.equal(office.get("code"), criteria.officeId()));
                predicates.add(builder.exists(subquery));
            }
            // Only the entity query (not the derived count query) accepts an ORDER BY clause.
            if (criteriaQuery.getResultType().equals(UserProfile.class)) {
                criteriaQuery.orderBy(toCriteriaOrders(sortDirectives, root, user, firm, builder));
            }
            return builder.and(predicates.toArray(Predicate[]::new));
        };
    }

    private static List<Order> toCriteriaOrders(List<SortDirective> directives, Root<UserProfile> root,
            Join<UserProfile, EntraUser> user, Join<UserProfile, Firm> firm, CriteriaBuilder builder) {
        List<Order> orders = new ArrayList<>();
        for (SortDirective directive : directives) {
            boolean ascending = directive.direction() == Sort.Direction.ASC;
            switch (directive.field()) {
                case "id" -> orders.add(toOrder(builder, ascending, root.get("id")));
                case "createdDate" -> orders.add(toOrder(builder, ascending, root.get("createdDate")));
                case "silasStatus" -> orders.add(toOrder(builder, ascending, root.get("silasStatus")));
                case "email" -> orders.add(toOrder(builder, ascending, user.get("email")));
                case "firmName" -> orders.add(toOrder(builder, ascending, firm.get("name")));
                case "fullName" -> {
                    orders.add(toOrder(builder, ascending, user.get("firstName")));
                    orders.add(toOrder(builder, ascending, user.get("lastName")));
                }
                // External single-firm users first, then external multi-firm users, then internal users.
                case "userType" -> orders.add(toOrder(builder, ascending, userTypeRank(root, user, builder)));
                default -> throw new InvalidRequestException(
                        InvalidRequestException.Reason.INVALID_PROFILE_SORT, "Unsupported profile sort");
            }
        }
        return orders;
    }

    private static Order toOrder(CriteriaBuilder builder, boolean ascending, Expression<?> expression) {
        return ascending ? builder.asc(expression) : builder.desc(expression);
    }

    private static Expression<Integer> userTypeRank(Root<UserProfile> root,
            Join<UserProfile, EntraUser> user, CriteriaBuilder builder) {
        return builder.<Integer>selectCase()
                .when(builder.and(builder.equal(root.get("userType"), UserType.EXTERNAL), builder.isFalse(user.get("multiFirmUser"))), 0)
                .when(builder.and(builder.equal(root.get("userType"), UserType.EXTERNAL), builder.isTrue(user.get("multiFirmUser"))), 1)
                .otherwise(2);
    }

    private static String escape(String text) {
        return text.replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_");
    }

    private static UserProfileSummaryView summary(UserProfile p) {
        var u = p.getEntraUser();
        return new UserProfileSummaryView(p.getId(), p.isActiveProfile(), p.getUserType(), u.getEmail(),
                u.getFirstName() + " " + u.getLastName(), p.getFirm() == null ? "" : p.getFirm().getName(),
                p.getFirm() == null ? "" : p.getFirm().getId().toString(), u.isMultiFirmUser(), u.getUserAccountStatus(),
                p.getSilasStatus(), !p.getAppRoles().isEmpty());
    }
}
