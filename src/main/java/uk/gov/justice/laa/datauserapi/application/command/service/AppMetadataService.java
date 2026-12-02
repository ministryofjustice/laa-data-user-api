package uk.gov.justice.laa.datauserapi.application.command.service;

import static net.logstash.logback.argument.StructuredArguments.kv;

import lombok.extern.slf4j.Slf4j;
import org.springframework.orm.ObjectOptimisticLockingFailureException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import uk.gov.justice.laa.datauserapi.application.command.app.ReorderAppsCommand;
import uk.gov.justice.laa.datauserapi.application.command.app.UpdateAppCommand;
import uk.gov.justice.laa.datauserapi.application.command.model.AppOrdinal;
import uk.gov.justice.laa.datauserapi.application.command.shared.repository.AppCommandRepository;
import uk.gov.justice.laa.datauserapi.contracts.response.CommandResult;
import uk.gov.justice.laa.datauserapi.dto.AuthenticatedEntraUser;
import uk.gov.justice.laa.datauserapi.entity.App;
import uk.gov.justice.laa.datauserapi.exception.AppNotFoundException;
import uk.gov.justice.laa.datauserapi.exception.ConcurrentModificationException;
import uk.gov.justice.laa.datauserapi.exception.InvalidRequestException;

import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * Updates app metadata and the catalogue display order. Both operations are DB-only: every input is
 * validated in full before anything is persisted, so an invalid update or reorder request leaves the
 * catalogue unchanged.
 */
@Slf4j
@Service
public class AppMetadataService {

    private final AppCommandRepository repository;

    public AppMetadataService(AppCommandRepository repository) {
        this.repository = repository;
    }

    @Transactional
    public CommandResult updateApp(UpdateAppCommand command, AuthenticatedEntraUser actor) {
        App app = repository.findById(command.appId())
                .orElseThrow(() -> new AppNotFoundException(command.appId()));

        if (command.description() != null) {
            app.setDescription(command.description());
        }
        if (command.active() != null) {
            app.setEnabled(command.active());
        }
        try {
            repository.save(app);
        } catch (ObjectOptimisticLockingFailureException ex) {
            throw new ConcurrentModificationException();
        }

        log.info("Updated app metadata",
                kv("appId", command.appId()),
                kv("actorEntraOid", actor.entraOid()));
        return CommandResult.success("Updated app " + command.appId());
    }

    @Transactional
    public CommandResult reorderApps(ReorderAppsCommand command, AuthenticatedEntraUser actor) {
        List<AppOrdinal> appOrdinals = command.appOrdinals();
        if (appOrdinals.isEmpty()) {
            return CommandResult.success("No apps to reorder");
        }

        validateNoDuplicatePairs(appOrdinals);
        validateNoConflictingOrdinals(appOrdinals);

        Map<UUID, Integer> ordinalsByAppId = new HashMap<>();
        for (AppOrdinal appOrdinal : appOrdinals) {
            ordinalsByAppId.put(appOrdinal.appId(), appOrdinal.ordinal());
        }

        List<App> apps = repository.findAllById(ordinalsByAppId.keySet());
        if (apps.size() != ordinalsByAppId.size()) {
            Set<UUID> foundIds = apps.stream().map(App::getId).collect(HashSet::new, Set::add, Set::addAll);
            UUID missingAppId = ordinalsByAppId.keySet().stream()
                    .filter(appId -> !foundIds.contains(appId))
                    .findFirst()
                    .orElseThrow();
            throw new AppNotFoundException(missingAppId);
        }

        apps.forEach(app -> app.setOrdinal(ordinalsByAppId.get(app.getId())));
        try {
            repository.saveAll(apps);
        } catch (ObjectOptimisticLockingFailureException ex) {
            throw new ConcurrentModificationException();
        }

        log.info("Reordered apps",
                kv("appIds", ordinalsByAppId.keySet()),
                kv("actorEntraOid", actor.entraOid()));
        return CommandResult.success("Reordered " + apps.size() + " apps");
    }

    private void validateNoDuplicatePairs(List<AppOrdinal> appOrdinals) {
        Set<AppOrdinal> distinctPairs = new LinkedHashSet<>(appOrdinals);
        if (distinctPairs.size() != appOrdinals.size()) {
            throw new InvalidRequestException(InvalidRequestException.Reason.DUPLICATE_APP_ORDINAL_PAIR,
                    "appOrdinals contains duplicate identical appId/ordinal pairs");
        }
    }

    private void validateNoConflictingOrdinals(List<AppOrdinal> appOrdinals) {
        Map<UUID, Integer> seenOrdinalsByAppId = new HashMap<>();
        for (AppOrdinal appOrdinal : appOrdinals) {
            Integer previousOrdinal = seenOrdinalsByAppId.putIfAbsent(appOrdinal.appId(), appOrdinal.ordinal());
            if (previousOrdinal != null && !previousOrdinal.equals(appOrdinal.ordinal())) {
                throw new InvalidRequestException(InvalidRequestException.Reason.CONFLICTING_APP_ORDINAL,
                        "appOrdinals contains conflicting ordinals for the same appId: " + appOrdinal.appId());
            }
        }
    }
}
