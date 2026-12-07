package uk.gov.justice.laa.datauserapi.application.query.mapper;

import jakarta.persistence.criteria.Join;
import jakarta.persistence.criteria.JoinType;
import jakarta.persistence.criteria.Predicate;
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
import uk.gov.justice.laa.datauserapi.security.opa.usersearch.UserSearchVisibilityFilter;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

/**
 * Builds the {@link Specification} for the user search query (contracts: {@link UserSearchCriteria}).
 * Row-level visibility (who may see which {@code EntraUser} rows) is supplied by OPA, already
 * resolved into a {@link UserSearchVisibilityFilter} before this mapper runs; this class only
 * translates it, alongside the caller-supplied search filters, into {@link Predicate}s. All joins
 * are created once here so the visibility and search predicates safely share them.
 */
@Component
public class UserSearchSpecificationMapper {

    public Specification<EntraUser> specification(UserSearchCriteria criteria, UserSearchVisibilityFilter visibility) {
        return (root, query, builder) -> {
            List<Predicate> predicates = new ArrayList<>();
            Join<EntraUser, UserProfile> up = root.join("userProfiles", JoinType.LEFT);
            Join<UserProfile, Firm> firm = up.join("firm", JoinType.LEFT);

            if (visibility instanceof UserSearchVisibilityFilter.Conditional conditional) {
                Map<String, FieldBinding> visibilityFields = Map.of(
                        "row.user_type", new FieldBinding(up.get("userType"), value -> UserType.valueOf((String) value)),
                        "row.firm_id", new FieldBinding(firm.get("id"), value -> UUID.fromString((String) value)),
                        "row.multi_firm_user", new FieldBinding(root.get("multiFirmUser")),
                        "row.has_profile", new FieldBinding(builder.isNotNull(up.get("id"))));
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

            query.distinct(true);
            return builder.and(predicates.toArray(Predicate[]::new));
        };
    }
}
