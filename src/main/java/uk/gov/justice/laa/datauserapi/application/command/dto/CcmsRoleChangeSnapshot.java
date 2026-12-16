package uk.gov.justice.laa.datauserapi.application.command.dto;

import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

public record CcmsRoleChangeSnapshot(CcmsSyncProfile profile, Map<String, Set<String>> desiredRolesByApplication) {
    public CcmsRoleChangeSnapshot {
        desiredRolesByApplication = desiredRolesByApplication.entrySet().stream()
                .collect(Collectors.toUnmodifiableMap(Map.Entry::getKey, entry -> Set.copyOf(entry.getValue())));
    }
}
