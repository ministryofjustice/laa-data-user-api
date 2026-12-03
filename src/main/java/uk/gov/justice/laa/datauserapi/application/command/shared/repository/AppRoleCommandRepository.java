package uk.gov.justice.laa.datauserapi.application.command.shared.repository;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;
import uk.gov.justice.laa.datauserapi.entity.AppRole;
import uk.gov.justice.laa.datauserapi.entity.RoleAssignment;
import uk.gov.justice.laa.datauserapi.entity.RoleAssignmentId;

import java.util.Collection;
import java.util.List;
import java.util.UUID;

@Repository
public interface AppRoleCommandRepository extends JpaRepository<AppRole, UUID> {

    @Query("""
            SELECT DISTINCT role FROM AppRole role
            JOIN FETCH role.app app
            WHERE role.id IN :roleIds
            """)
    List<AppRole> findAllWithAppsByIdIn(@Param("roleIds") Collection<UUID> roleIds);

    @Query("""
            SELECT DISTINCT assignment FROM RoleAssignment assignment
            JOIN FETCH assignment.assignableRole assignable
            JOIN FETCH assignable.app assignableApp
            JOIN FETCH assignment.assigningRole assigning
            JOIN FETCH assigning.app assigningApp
            WHERE assignable.id IN :roleIds
                AND assignableApp.enabled = true
                AND assigningApp.enabled = true
            """)
    List<RoleAssignment> findAssignmentRestrictionsByAssignableRoleIds(@Param("roleIds") Collection<UUID> roleIds);
}
