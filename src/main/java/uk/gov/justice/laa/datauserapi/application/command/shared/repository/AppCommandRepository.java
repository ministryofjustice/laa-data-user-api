package uk.gov.justice.laa.datauserapi.application.command.shared.repository;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;
import uk.gov.justice.laa.datauserapi.entity.App;

import java.util.List;
import java.util.Set;
import java.util.UUID;

@Repository
public interface AppCommandRepository extends JpaRepository<App, UUID> {
    @Query("SELECT app FROM App app WHERE app.id IN :appIds AND app.enabled = true")
    List<App> findEnabledApps(@Param("appIds") Set<UUID> appIds);
}
