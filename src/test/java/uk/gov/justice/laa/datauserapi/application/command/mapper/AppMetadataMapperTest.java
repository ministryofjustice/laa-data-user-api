package uk.gov.justice.laa.datauserapi.application.command.mapper;

import org.junit.jupiter.api.Test;
import uk.gov.justice.laa.datauserapi.application.command.app.ReorderAppsCommand;
import uk.gov.justice.laa.datauserapi.application.command.app.UpdateAppCommand;
import uk.gov.justice.laa.datauserapi.application.command.model.AppOrdinal;
import uk.gov.justice.laa.datauserapi.contracts.request.AppOrdinalRequest;
import uk.gov.justice.laa.datauserapi.contracts.request.ReorderAppsRequest;
import uk.gov.justice.laa.datauserapi.contracts.request.UpdateAppRequest;

import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

class AppMetadataMapperTest {

    private final AppMetadataMapper mapper = new AppMetadataMapper();

    @Test
    void toUpdateAppCommand_mapsAllFields() {
        UUID appId = UUID.randomUUID();

        UpdateAppCommand command = mapper.toUpdateAppCommand(new UpdateAppRequest(appId, "New description", false));

        assertThat(command.appId()).isEqualTo(appId);
        assertThat(command.description()).isEqualTo("New description");
        assertThat(command.active()).isFalse();
    }

    @Test
    void toUpdateAppCommand_preservesNullOptionalFields() {
        UUID appId = UUID.randomUUID();

        UpdateAppCommand command = mapper.toUpdateAppCommand(new UpdateAppRequest(appId, null, null));

        assertThat(command.description()).isNull();
        assertThat(command.active()).isNull();
    }

    @Test
    void toReorderAppsCommand_mapsEachPair() {
        UUID firstAppId = UUID.randomUUID();
        UUID secondAppId = UUID.randomUUID();
        ReorderAppsRequest request = new ReorderAppsRequest(List.of(
                new AppOrdinalRequest(firstAppId, 0),
                new AppOrdinalRequest(secondAppId, 1)));

        ReorderAppsCommand command = mapper.toReorderAppsCommand(request);

        assertThat(command.appOrdinals()).containsExactly(
                new AppOrdinal(firstAppId, 0),
                new AppOrdinal(secondAppId, 1));
    }
}
