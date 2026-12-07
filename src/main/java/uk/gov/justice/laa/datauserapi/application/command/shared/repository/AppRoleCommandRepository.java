package uk.gov.justice.laa.datauserapi.application.command.shared.repository;

import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import uk.gov.justice.laa.datauserapi.entity.AppRole;

/** Command-side access to app roles. A role is eligible for assignment-restriction changes only while its
 * application is active, mirroring the query-side catalogue eligibility rule. */
@Repository
public interface AppRoleCommandRepository extends JpaRepository<AppRole, UUID> {

    @Query("""
            SELECT ar FROM AppRole ar
            JOIN FETCH ar.app a
            WHERE a.enabled = true AND ar.id = :id
            """)
    Optional<AppRole> findEligibleById(@Param("id") UUID id);

    @Query("""
            SELECT ar FROM AppRole ar
            JOIN FETCH ar.app a
            WHERE a.enabled = true AND ar.id IN :ids
            """)
    List<AppRole> findAllEligibleById(@Param("ids") Collection<UUID> ids);
}
