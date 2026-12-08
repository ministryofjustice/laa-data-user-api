package uk.gov.justice.laa.datauserapi.application.command.shared.repository;

import java.util.List;
import java.util.UUID;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.stereotype.Repository;

import uk.gov.justice.laa.datauserapi.application.command.approle.RoleAssignmentPermission;
import uk.gov.justice.laa.datauserapi.entity.RoleAssignment;
import uk.gov.justice.laa.datauserapi.entity.RoleAssignmentId;

/** Command-side access to the role assignment graph. */
@Repository
public interface RoleAssignmentCommandRepository extends JpaRepository<RoleAssignment, RoleAssignmentId> {

    List<RoleAssignment> findByAssignableRole_Id(UUID assignableRoleId);

    void deleteByAssignableRole_Id(UUID assignableRoleId);

    @Query("""
            SELECT new uk.gov.justice.laa.datauserapi.application.command.approle.RoleAssignmentPermission(
                ra.assigningRole.id, ra.assignableRole.id)
            FROM RoleAssignment ra
            """)
    List<RoleAssignmentPermission> findAllEdges();
}
