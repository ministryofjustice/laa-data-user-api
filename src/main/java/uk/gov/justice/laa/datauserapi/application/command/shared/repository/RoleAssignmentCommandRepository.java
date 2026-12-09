package uk.gov.justice.laa.datauserapi.application.command.shared.repository;

import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.Repository;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Component;
import uk.gov.justice.laa.datauserapi.entity.RoleAssignment;
import uk.gov.justice.laa.datauserapi.entity.RoleAssignmentId;

import java.util.Set;
import java.util.UUID;

@Component
public interface RoleAssignmentCommandRepository extends Repository<RoleAssignment, RoleAssignmentId> {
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
}
