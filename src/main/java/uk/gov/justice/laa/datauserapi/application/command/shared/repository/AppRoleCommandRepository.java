package uk.gov.justice.laa.datauserapi.application.command.shared.repository;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;
import uk.gov.justice.laa.datauserapi.entity.AppRole;

import java.util.List;
import java.util.Set;
import java.util.UUID;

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
}
