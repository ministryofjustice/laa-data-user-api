package uk.gov.justice.laa.datauserapi.application.query.service;

import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import uk.gov.justice.laa.datauserapi.application.query.dto.AuditAccountRow;
import uk.gov.justice.laa.datauserapi.application.query.dto.AuditProfileRow;
import uk.gov.justice.laa.datauserapi.application.query.dto.AuditStatusHistoryRow;
import uk.gov.justice.laa.datauserapi.application.query.dto.AuditVisibleProfiles;
import uk.gov.justice.laa.datauserapi.application.query.mapper.AuditProfileMapper;
import uk.gov.justice.laa.datauserapi.application.query.mapper.AuditQueryMapper;
import uk.gov.justice.laa.datauserapi.application.query.queryaudit.AuditUserDetailQuery;
import uk.gov.justice.laa.datauserapi.application.query.shared.repository.AuditQueryRepository;
import uk.gov.justice.laa.datauserapi.application.query.shared.repository.AuditUserAccessRepository;
import uk.gov.justice.laa.datauserapi.contracts.response.AuditUserDetailView;
import uk.gov.justice.laa.datauserapi.contracts.response.UserProfileDetailView;
import uk.gov.justice.laa.datauserapi.dto.AuthenticatedEntraUser;
import uk.gov.justice.laa.datauserapi.dto.EntraUserDto;
import uk.gov.justice.laa.datauserapi.exception.UserNotFoundException;

import java.util.List;
import java.util.UUID;

/**
 * Assembles an account's audit detail. Visibility is decided by {@link AuditAccessGuard} from lightweight rows; only
 * the visible profiles that are returned have their firm, roles and offices loaded.
 */
@Service
@Transactional(readOnly = true)
public class AuditUserDetailService {

    static final int MAX_HISTORY_ITEMS = 500;

    private final AuditUserAccessRepository accessRepository;
    private final AuditQueryRepository auditRepository;
    private final AuditAccessGuard accessGuard;
    private final AuditProfileMapper profileMapper;
    private final AuditQueryMapper auditMapper;

    public AuditUserDetailService(AuditUserAccessRepository accessRepository,
                                  AuditQueryRepository auditRepository,
                                  AuditAccessGuard accessGuard,
                                  AuditProfileMapper profileMapper,
                                  AuditQueryMapper auditMapper) {
        this.accessRepository = accessRepository;
        this.auditRepository = auditRepository;
        this.accessGuard = accessGuard;
        this.profileMapper = profileMapper;
        this.auditMapper = auditMapper;
    }

    public AuditUserDetailView getDetail(AuditUserDetailQuery query, AuthenticatedEntraUser actor) {
        String oid = query.userEntraObjectId();
        AuditAccountRow account = accessRepository.findAccount(oid)
                .orElseThrow(() -> new UserNotFoundException(oid));
        List<AuditProfileRow> profileRows = accessRepository.findProfileRows(oid);
        accessGuard.requireAccountVisible(account, profileRows, actor);

        AuditVisibleProfiles visible = accessGuard.selectVisibleProfiles(profileRows, actor);
        EntraUserDto accountDto = profileMapper.toAccountDto(account);
        List<UserProfileDetailView> returnedProfiles = loadProfileDetails(accountDto, visible.returned());
        List<AuditStatusHistoryRow> history = auditRepository.findStatusHistory(
                account.entraOid(), PageRequest.of(0, MAX_HISTORY_ITEMS));
        return auditMapper.toDetailView(accountDto, returnedProfiles, visible.visibleCount(), history);
    }

    private List<UserProfileDetailView> loadProfileDetails(EntraUserDto account, List<AuditProfileRow> returned) {
        List<UUID> selectedIds = returned.stream().map(AuditProfileRow::id).toList();
        if (selectedIds.isEmpty()) {
            return List.of();
        }
        return profileMapper.toOrderedProfileDetailViews(
                account, accessRepository.findProfilesWithDetails(selectedIds), selectedIds);
    }
}
