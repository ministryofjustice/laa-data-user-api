package uk.gov.justice.laa.datauserapi.application.query.shared.repository;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.data.repository.Repository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Component;
import uk.gov.justice.laa.datauserapi.application.query.dto.UserAccountStatusView;
import uk.gov.justice.laa.datauserapi.entity.EntraUser;

import java.util.Optional;
import java.util.UUID;

@Component
public interface EntraUserQueryRepository extends Repository<EntraUser, UUID> {

    @Query("""
        SELECT new uk.gov.justice.laa.datauserapi.application.query.dto.UserAccountStatusView(
            u.entraOid,
            u.email,
            u.userAccountStatus,
            u.lastModified
        )
        FROM EntraUser u
        WHERE u.entraOid = :userEntraObjectId
        """)
    Optional<UserAccountStatusView> findStatusByUserEntraObjectId(
            @Param("userEntraObjectId") String userEntraObjectId);

    @Query("""
    SELECT DISTINCT u
    FROM EntraUser u
        JOIN FETCH u.userProfiles up
        LEFT JOIN FETCH up.appRoles ar
        LEFT JOIN FETCH up.offices o
    WHERE u.entraOid = :userEntraObjectId
      AND up.activeProfile = true
        """)
    Optional<EntraUser> findUserAccountSummaryByUserEntraObjectId(
            @Param("userEntraObjectId") String userEntraObjectId);

    Optional<EntraUser> findByEntraOid(String entraOid);

    // Visibility (which rows the actor may see, derived from an OPA Compile API filter) and the
    // caller-supplied search filters are both expressed as a Specification built in
    // UserSearchSpecificationMapper, rather than a static JPQL @Query, since the OPA-derived
    // predicate cannot be composed into a JPQL string query.
    Page<EntraUser> findAll(Specification<EntraUser> specification, Pageable pageable);
}
