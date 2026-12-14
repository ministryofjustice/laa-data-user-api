package uk.gov.justice.laa.datauserapi.application.query.service;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import uk.gov.justice.laa.datauserapi.application.query.dto.AuditActorRow;
import uk.gov.justice.laa.datauserapi.application.query.dto.DeletedUserAuditRow;
import uk.gov.justice.laa.datauserapi.application.query.mapper.AuditQueryMapper;
import uk.gov.justice.laa.datauserapi.application.query.policy.DeletedUserRecordVisibility;
import uk.gov.justice.laa.datauserapi.application.query.queryaudit.DeletedUsersAuditQuery;
import uk.gov.justice.laa.datauserapi.application.query.shared.repository.AuditQueryRepository;
import uk.gov.justice.laa.datauserapi.contracts.dto.AuditDeletedUsersCriteria;
import uk.gov.justice.laa.datauserapi.contracts.response.DeletedUserAuditPage;
import uk.gov.justice.laa.datauserapi.dto.AuthenticatedEntraUser;

import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * Pages deleted-user audit snapshots. Visibility of the records is decided by {@link DeletedUserRecordVisibility};
 * an actor who may not see them receives an empty page and the repository is not queried.
 */
@Service
@Transactional(readOnly = true)
public class DeletedUsersAuditService {

    static final int DEFAULT_PAGE_SIZE = 20;
    static final int MAX_PAGE_SIZE = 100;
    private static final String MATCH_ALL = "%";

    private final AuditQueryRepository auditRepository;
    private final AuditQueryMapper auditMapper;

    private final DeletedUserRecordVisibility recordVisibility;

    public DeletedUsersAuditService(AuditQueryRepository auditRepository, AuditQueryMapper auditMapper,
                                    DeletedUserRecordVisibility recordVisibility) {
        this.auditRepository = auditRepository;
        this.auditMapper = auditMapper;
        this.recordVisibility = recordVisibility;
    }

    public DeletedUserAuditPage getDeletedUsers(DeletedUsersAuditQuery query, AuthenticatedEntraUser actor) {
        AuditDeletedUsersCriteria criteria = query.criteria();
        int pageNumber = criteria.pageNumber() == null ? 0 : criteria.pageNumber();
        int pageSize = criteria.pageSize() == null ? DEFAULT_PAGE_SIZE : Math.min(criteria.pageSize(), MAX_PAGE_SIZE);

        Pageable pageable = PageRequest.of(pageNumber, pageSize);
        Page<DeletedUserAuditRow> page = recordVisibility.canViewDeletedRecords(actor)
                ? withDeletedByEntraOids(auditRepository.findDeletedUsers(toEmailPattern(criteria.emailQuery()), pageable))
                : Page.empty(pageable);
        return auditMapper.toDeletedPage(page);
    }

    /**
     * Snapshots store the deleting actor's {@code entra_user.id}. Resolves it to the actor's Entra object id with one
     * batched lookup for the page; an actor that no longer exists keeps the stored value.
     */
    private Page<DeletedUserAuditRow> withDeletedByEntraOids(Page<DeletedUserAuditRow> page) {
        Set<UUID> actorIds = page.getContent().stream()
                .map(row -> parseActorId(row.deletedBy()))
                .flatMap(Optional::stream)
                .collect(Collectors.toSet());
        if (actorIds.isEmpty()) {
            return page;
        }
        Map<UUID, String> oidByActorId = auditRepository.findActorOids(actorIds).stream()
                .collect(Collectors.toMap(AuditActorRow::id, AuditActorRow::entraOid));
        return page.map(row -> parseActorId(row.deletedBy())
                .map(oidByActorId::get)
                .map(row::withDeletedBy)
                .orElse(row));
    }

    private static Optional<UUID> parseActorId(String storedActor) {
        try {
            return Optional.of(UUID.fromString(storedActor));
        } catch (IllegalArgumentException ex) {
            return Optional.empty();
        }
    }

    private String toEmailPattern(String emailQuery) {
        if (emailQuery == null || emailQuery.isBlank()) {
            return MATCH_ALL;
        }
        String escaped = emailQuery.trim().toLowerCase(Locale.ROOT)
                .replace("\\", "\\\\")
                .replace("%", "\\%")
                .replace("_", "\\_");
        return "%" + escaped + "%";
    }
}
