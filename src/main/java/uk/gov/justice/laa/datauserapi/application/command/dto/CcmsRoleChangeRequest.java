package uk.gov.justice.laa.datauserapi.application.command.dto;

import java.time.LocalDateTime;
import java.util.Set;
import java.util.UUID;

public record CcmsRoleChangeRequest(UUID profileId, Set<UUID> changedAppIds,
                                    LocalDateTime mutationVersion, boolean previouslySynchronised) {
    public CcmsRoleChangeRequest {
        changedAppIds = Set.copyOf(changedAppIds);
    }
}
