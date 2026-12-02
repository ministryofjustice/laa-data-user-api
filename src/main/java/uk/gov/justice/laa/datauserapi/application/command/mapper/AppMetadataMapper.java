package uk.gov.justice.laa.datauserapi.application.command.mapper;

import org.springframework.stereotype.Component;
import uk.gov.justice.laa.datauserapi.application.command.app.ReorderAppsCommand;
import uk.gov.justice.laa.datauserapi.application.command.app.UpdateAppCommand;
import uk.gov.justice.laa.datauserapi.application.command.model.AppOrdinal;
import uk.gov.justice.laa.datauserapi.contracts.request.ReorderAppsRequest;
import uk.gov.justice.laa.datauserapi.contracts.request.UpdateAppRequest;

@Component
public class AppMetadataMapper {

    public UpdateAppCommand toUpdateAppCommand(UpdateAppRequest request) {
        return UpdateAppCommand.builder()
                .appId(request.appId())
                .description(request.description())
                .active(request.active())
                .build();
    }

    public ReorderAppsCommand toReorderAppsCommand(ReorderAppsRequest request) {
        return ReorderAppsCommand.builder()
                .appOrdinals(request.appOrdinals().stream()
                        .map(appOrdinal -> new AppOrdinal(appOrdinal.appId(), appOrdinal.ordinal()))
                        .toList())
                .build();
    }
}
