package uk.gov.justice.laa.datauserapi.application.command.service;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.orm.ObjectOptimisticLockingFailureException;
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

import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyCollection;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class AppMetadataServiceTest {

    @Mock
    private AppCommandRepository repository;

    private final AuthenticatedEntraUser actor = AuthenticatedEntraUser.builder().entraOid("actor-oid").build();

    private AppMetadataService service;

    private App appBefore(UUID id, String description, boolean enabled, int ordinal) {
        return App.builder().id(id).description(description).enabled(enabled).ordinal(ordinal).build();
    }

    @Test
    void updateApp_appliesSuppliedFieldsAndLeavesOmittedFieldsUnchanged() {
        service = new AppMetadataService(repository);
        UUID appId = UUID.randomUUID();
        App app = appBefore(appId, "Old description", true, 0);
        when(repository.findById(appId)).thenReturn(Optional.of(app));

        CommandResult result = service.updateApp(
                UpdateAppCommand.builder().appId(appId).description("New description").build(), actor);

        assertThat(result.success()).isTrue();
        assertThat(app.getDescription()).isEqualTo("New description");
        assertThat(app.isEnabled()).isTrue();
        verify(repository).save(app);
    }

    @Test
    void updateApp_appliesActiveFalse() {
        service = new AppMetadataService(repository);
        UUID appId = UUID.randomUUID();
        App app = appBefore(appId, "Description", true, 0);
        when(repository.findById(appId)).thenReturn(Optional.of(app));

        service.updateApp(UpdateAppCommand.builder().appId(appId).active(false).build(), actor);

        assertThat(app.isEnabled()).isFalse();
        assertThat(app.getDescription()).isEqualTo("Description");
    }

    @Test
    void updateApp_unknownAppThrowsNotFound() {
        service = new AppMetadataService(repository);
        UUID appId = UUID.randomUUID();
        when(repository.findById(appId)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.updateApp(UpdateAppCommand.builder().appId(appId).build(), actor))
                .isInstanceOf(AppNotFoundException.class);
        verify(repository, never()).save(any(App.class));
    }

    @Test
    void updateApp_concurrentModificationDuringSaveIsSurfacedAsConflict() {
        service = new AppMetadataService(repository);
        UUID appId = UUID.randomUUID();
        App app = appBefore(appId, "Description", true, 0);
        when(repository.findById(appId)).thenReturn(Optional.of(app));
        when(repository.save(app)).thenThrow(new ObjectOptimisticLockingFailureException(App.class, appId));

        assertThatThrownBy(() -> service.updateApp(
                UpdateAppCommand.builder().appId(appId).description("New description").build(), actor))
                .isInstanceOf(ConcurrentModificationException.class);
    }

    @Test
    void reorderApps_emptyListIsNoOpSuccess() {
        service = new AppMetadataService(repository);

        CommandResult result = service.reorderApps(ReorderAppsCommand.builder().appOrdinals(List.of()).build(), actor);

        assertThat(result.success()).isTrue();
        verify(repository, never()).findAllById(anyCollection());
        verify(repository, never()).saveAll(anyList());
    }

    @Test
    void reorderApps_partialRequestUpdatesOnlyListedAppsOrdinals() {
        service = new AppMetadataService(repository);
        UUID appId = UUID.randomUUID();
        App app = appBefore(appId, "Description", true, 5);
        when(repository.findAllById(anyCollection())).thenReturn(List.of(app));

        CommandResult result = service.reorderApps(
                ReorderAppsCommand.builder().appOrdinals(List.of(new AppOrdinal(appId, 2))).build(), actor);

        assertThat(result.success()).isTrue();
        assertThat(app.getOrdinal()).isEqualTo(2);
        verify(repository).saveAll(List.of(app));
    }

    @Test
    void reorderApps_unknownAppThrowsNotFoundAndMakesNoChanges() {
        service = new AppMetadataService(repository);
        UUID knownAppId = UUID.randomUUID();
        UUID unknownAppId = UUID.randomUUID();
        when(repository.findAllById(anyCollection()))
                .thenReturn(List.of(appBefore(knownAppId, "Description", true, 0)));

        assertThatThrownBy(() -> service.reorderApps(ReorderAppsCommand.builder()
                .appOrdinals(List.of(new AppOrdinal(knownAppId, 1), new AppOrdinal(unknownAppId, 2)))
                .build(), actor))
                .isInstanceOf(AppNotFoundException.class);
        verify(repository, never()).saveAll(anyCollection());
    }

    @Test
    void reorderApps_concurrentModificationDuringSaveIsSurfacedAsConflict() {
        service = new AppMetadataService(repository);
        UUID appId = UUID.randomUUID();
        App app = appBefore(appId, "Description", true, 0);
        when(repository.findAllById(anyCollection())).thenReturn(List.of(app));
        when(repository.saveAll(List.of(app))).thenThrow(new ObjectOptimisticLockingFailureException(App.class, appId));

        assertThatThrownBy(() -> service.reorderApps(
                ReorderAppsCommand.builder().appOrdinals(List.of(new AppOrdinal(appId, 3))).build(), actor))
                .isInstanceOf(ConcurrentModificationException.class);
    }

    @Test
    void reorderApps_duplicateIdenticalPairRejectedWithNoChanges() {
        service = new AppMetadataService(repository);
        UUID appId = UUID.randomUUID();

        assertThatThrownBy(() -> service.reorderApps(ReorderAppsCommand.builder()
                .appOrdinals(List.of(new AppOrdinal(appId, 1), new AppOrdinal(appId, 1)))
                .build(), actor))
                .isInstanceOfSatisfying(InvalidRequestException.class,
                        ex -> assertThat(ex.reason())
                                .isEqualTo(InvalidRequestException.Reason.DUPLICATE_APP_ORDINAL_PAIR));
        verify(repository, never()).findAllById(anyCollection());
        verify(repository, never()).saveAll(anyCollection());
    }

    @Test
    void reorderApps_conflictingOrdinalsForSameAppRejectedWithNoChanges() {
        service = new AppMetadataService(repository);
        UUID appId = UUID.randomUUID();

        assertThatThrownBy(() -> service.reorderApps(ReorderAppsCommand.builder()
                .appOrdinals(List.of(new AppOrdinal(appId, 1), new AppOrdinal(appId, 2)))
                .build(), actor))
                .isInstanceOfSatisfying(InvalidRequestException.class,
                        ex -> assertThat(ex.reason())
                                .isEqualTo(InvalidRequestException.Reason.CONFLICTING_APP_ORDINAL));
        verify(repository, never()).findAllById(anyCollection());
        verify(repository, never()).saveAll(anyCollection());
    }

    @Test
    void reorderApps_sameOrdinalAcrossDifferentAppsIsAllowed() {
        service = new AppMetadataService(repository);
        UUID firstAppId = UUID.randomUUID();
        UUID secondAppId = UUID.randomUUID();
        App first = appBefore(firstAppId, "A", true, 0);
        App second = appBefore(secondAppId, "B", true, 1);
        when(repository.findAllById(anyCollection())).thenReturn(List.of(first, second));

        CommandResult result = service.reorderApps(ReorderAppsCommand.builder()
                .appOrdinals(List.of(new AppOrdinal(firstAppId, 3), new AppOrdinal(secondAppId, 3)))
                .build(), actor);

        assertThat(result.success()).isTrue();
        assertThat(first.getOrdinal()).isEqualTo(3);
        assertThat(second.getOrdinal()).isEqualTo(3);
    }
}
