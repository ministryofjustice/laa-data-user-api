package uk.gov.justice.laa.datauserapi.application.command.shared.repository;

import java.util.List;
import java.util.UUID;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.Repository;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Component;
import org.springframework.stereotype.Repository;

import uk.gov.justice.laa.datauserapi.application.command.approle.RoleAssignmentPermission;
import uk.gov.justice.laa.datauserapi.entity.RoleAssignment;
import uk.gov.justice.laa.datauserapi.entity.RoleAssignmentId;

import java.util.Set;
import java.util.UUID;

@Component
public interface RoleAssignmentCommandRepository extends Repository<RoleAssignment, RoleAssignmentId> {

    /** Fixed key for the global restriction-update advisory lock: every caller locks the same value. */
    String RESTRICTIONS_LOCK_KEY = "role_assignment_restrictions";

    @Query("""
        SELECT DISTINCT assignable.id
        FROM RoleAssignment assignment
        JOIN assignment.assignableRole assignable
        JOIN assignable.app assignableApp
        JOIN assignment.assigningRole assigning
        JOIN assigning.app assigningApp
        WHERE assignable.id IN :roleIds
          AND assigning.id IN :assigningRoleIds
          AND assignableApp.enabled = true
          AND assigningApp.enabled = true
        """)
    Set<UUID> findRoleIdsAllowedForAssignment(@Param("roleIds") Set<UUID> roleIds,
                                             @Param("assigningRoleIds") Set<UUID> assigningRoleIds);

    @Query("""
        SELECT DISTINCT assignable.id
        FROM RoleAssignment assignment
        JOIN assignment.assignableRole assignable
        WHERE assignable.id IN :roleIds
        """)
    Set<UUID> findRoleIdsWithAssignmentRestrictions(@Param("roleIds") Set<UUID> roleIds);


    List<RoleAssignment> findByAssignableRole_Id(UUID assignableRoleId);

    void deleteByAssignableRole_Id(UUID assignableRoleId);


@Query("""
        SELECT new uk.gov.justice.laa.datauserapi.application.command.approle.RoleAssignmentPermission(
        ra.assigningRole.id, ra.assignableRole.id)
        FROM RoleAssignment ra
        """)
    List<RoleAssignmentPermission> findAllEdges();

    /**
     * Serialises every restriction-update transaction against every other one, regardless of which roles
     * they touch, so a cycle cannot be assembled from several concurrent requests whose locked role sets
     * are individually disjoint. Held for the duration of the current transaction only.
     */
    default void lockRestrictionsUpdate() {
        acquireRestrictionsLock(RESTRICTIONS_LOCK_KEY);
    }

    @Query(value = "select pg_advisory_xact_lock(hashtextextended(:key, 0))", nativeQuery = true)
    void acquireRestrictionsLock(@Param("key") String key);

    }