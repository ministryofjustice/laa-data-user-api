package uk.gov.justice.laa.datauserapi.application.command.shared.repository;

import java.util.List;
import java.util.UUID;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import uk.gov.justice.laa.datauserapi.application.command.approle.RoleAssignmentPermission;
import uk.gov.justice.laa.datauserapi.entity.RoleAssignment;
import uk.gov.justice.laa.datauserapi.entity.RoleAssignmentId;

/** Command-side access to the role assignment graph. */
@Repository
public interface RoleAssignmentCommandRepository extends JpaRepository<RoleAssignment, RoleAssignmentId> {

    /** Fixed key for the global restriction-update advisory lock: every caller locks the same value. */
    String RESTRICTIONS_LOCK_KEY = "role_assignment_restrictions";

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
