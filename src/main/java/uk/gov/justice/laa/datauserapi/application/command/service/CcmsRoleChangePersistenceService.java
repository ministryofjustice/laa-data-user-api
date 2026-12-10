package uk.gov.justice.laa.datauserapi.application.command.service;

import java.util.HashMap;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import uk.gov.justice.laa.datauserapi.application.command.dto.CcmsRoleChangeRequest;
import uk.gov.justice.laa.datauserapi.application.command.dto.CcmsRoleChangeSnapshot;
import uk.gov.justice.laa.datauserapi.application.command.mapper.CcmsSyncProfileMapper;
import uk.gov.justice.laa.datauserapi.application.command.shared.repository.AppCommandRepository;
import uk.gov.justice.laa.datauserapi.application.command.shared.repository.UserProfileCommandRepository;
import uk.gov.justice.laa.datauserapi.exception.CcmsSyncException;

@Service
public class CcmsRoleChangePersistenceService {
    private final UserProfileCommandRepository profiles;
    private final AppCommandRepository apps;
    private final CcmsSyncProfileMapper mapper;

    public CcmsRoleChangePersistenceService(UserProfileCommandRepository profiles,
                                            AppCommandRepository apps, CcmsSyncProfileMapper mapper) {
        this.profiles = profiles;
        this.apps = apps;
        this.mapper = mapper;
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW, readOnly = true)
    public Optional<CcmsRoleChangeSnapshot> load(CcmsRoleChangeRequest request) {
        var entity = profiles.findCcmsSyncProfile(request.profileId());
        if (entity.isEmpty()) {
            return Optional.empty();
        }
        var profile = mapper.toSnapshotAllowEmpty(entity.get());
        var changedApps = apps.findAllById(request.changedAppIds());
        if (changedApps.size() != request.changedAppIds().size()) {
            throw new CcmsSyncException(CcmsSyncException.Reason.INVALID_PROFILE);
        }
        Map<String, Set<String>> desired = new HashMap<>();
        for (var app : changedApps) {
            String oid = app.getEntraOid();
            if (oid == null || oid.isBlank()) {
                throw new CcmsSyncException(CcmsSyncException.Reason.INVALID_PROFILE);
            }
            desired.put(oid, profile.rolesByApplication().getOrDefault(oid, Set.of()));
        }
        return Optional.of(new CcmsRoleChangeSnapshot(profile, desired));
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public boolean markSuccessful(CcmsRoleChangeRequest request, String actorOid) {
        return profiles.markCcmsRoleChangeSuccessful(request.profileId(), request.mutationVersion()) == 1;
    }
}
