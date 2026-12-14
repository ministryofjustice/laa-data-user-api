package uk.gov.justice.laa.datauserapi.application.command.shared.repository;

import java.util.Collection;
import java.util.List;
import java.util.UUID;

import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import uk.gov.justice.laa.datauserapi.entity.AppRole;

import java.util.List;
import java.util.Set;
import java.util.UUID;

/** Command-side access to app roles. A role is eligible for assignment-restriction changes only while its
 * application is active, mirroring the query-side catalogue eligibility rule. */
@Repository
public interface AppRoleCommandRepository extends JpaRepository<AppRole, UUID> {


    @Query("""
        SELECT DISTINCT role FROM AppRole role
        JOIN FETCH role.app app
        WHERE role.id IN :roleIds AND app.enabled = true
        """)
    List<AppRole> findEnabledRoles(@Param("roleIds") Set<UUID> roleIds);

    @Query("""
        SELECT DISTINCT role FROM UserProfile profile
        JOIN profile.appRoles role
        JOIN FETCH role.app
        WHERE profile.entraUser.id = :entraUserId AND profile.id <> :excludedProfileId
        """)
    List<AppRole> findRolesAcrossUserProfiles(@Param("entraUserId") UUID entraUserId,
                                              @Param("excludedProfileId") UUID excludedProfileId);

    /**
     * Locks every matching role (regardless of its application's active status) before any read of its
     * assignment restrictions, so that concurrent requests touching the same role are serialized. IDs are
     * returned in a deterministic (ascending) order so callers acquiring locks for several overlapping
     * requests always do so in the same order, avoiding deadlock.
     */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("""
            SELECT ar FROM AppRole ar
            JOIN FETCH ar.app a
            WHERE ar.id IN :ids
            ORDER BY ar.id
            """)
    List<AppRole> findAllByIdForUpdate(@Param("ids") Collection<UUID> ids);
}
