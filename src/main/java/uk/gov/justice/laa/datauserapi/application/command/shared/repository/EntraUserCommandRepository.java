package uk.gov.justice.laa.datauserapi.application.command.shared.repository;

import jakarta.persistence.LockModeType;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;
import uk.gov.justice.laa.datauserapi.entity.EntraUser;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Repository
public interface EntraUserCommandRepository extends JpaRepository<EntraUser, UUID> {

    @Query("""
        SELECT DISTINCT u
        FROM EntraUser u
        JOIN u.userProfiles p
        WHERE p.firm is not null
          AND p.firm.code = :firmCode
        ORDER BY u.id
        """)
    List<EntraUser> findUsersByFirmCode(@Param("firmCode") String firmCode);

    @Query("""
        SELECT u.entraOid FROM EntraUser u
        WHERE EXISTS (
            SELECT p.id FROM UserProfile p
            WHERE p.entraUser = u AND p.firm.code = :firmCode
        )
        ORDER BY u.id
        """)
    List<String> findUserEntraOidsByFirmCode(@Param("firmCode") String firmCode);

    // Entra OIDs are matched case-insensitively because UUID.toString() always yields lowercase.
    @Query("SELECT u FROM EntraUser u WHERE lower(u.entraOid) = lower(:entraOid)")
    Optional<EntraUser> findByEntraOid(@Param("entraOid") String entraOid);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT u FROM EntraUser u WHERE lower(u.entraOid) = lower(:entraOid)")
    Optional<EntraUser> findByEntraOidForUpdate(@Param("entraOid") String entraOid);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT u FROM EntraUser u WHERE u.id = :id")
    Optional<EntraUser> findByIdForUpdate(@Param("id") UUID id);

    boolean existsByEmailIgnoreCaseAndIdNot(String email, UUID id);

    @Query("SELECT u.id FROM EntraUser u ORDER BY u.id")
    List<UUID> findRefreshUserIds(Pageable pageable);

    @Query("SELECT u.id FROM EntraUser u WHERE u.id > :afterId ORDER BY u.id")
    List<UUID> findRefreshUserIdsAfter(@Param("afterId") UUID afterId, Pageable pageable);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT u FROM EntraUser u WHERE u.id IN :ids ORDER BY u.id")
    List<EntraUser> findRefreshUsersForUpdate(@Param("ids") List<UUID> ids);
}
