package uk.gov.justice.laa.datauserapi.application.query.service;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import uk.gov.justice.laa.datauserapi.contracts.response.UserProfileQueryPage;
import uk.gov.justice.laa.datauserapi.contracts.dto.UserSearchCriteria;
import uk.gov.justice.laa.datauserapi.application.query.mapper.UserViewMapper;
import uk.gov.justice.laa.datauserapi.application.query.queryusersearch.SearchUsersQuery;
import uk.gov.justice.laa.datauserapi.contracts.domain.UserType;
import uk.gov.justice.laa.datauserapi.dto.AuthenticatedEntraUser;
import uk.gov.justice.laa.datauserapi.dto.EntraUserDto;
import uk.gov.justice.laa.datauserapi.model.Permission;

import java.util.UUID;

@Service
@Transactional(readOnly = true)
public class UserSearchService {

    private final UserAccountQueryService queryService;
    private final UserViewMapper userViewMapper;

    public UserSearchService(
            UserAccountQueryService queryService,
            UserViewMapper userViewMapper) {
        this.queryService = queryService;
        this.userViewMapper = userViewMapper;
    }

    public UserProfileQueryPage search(SearchUsersQuery query, AuthenticatedEntraUser actor) {
        UserSearchCriteria criteria = query.criteria();
        
        UserType actorUserType = actor.activeProfile().userType();
        UUID actorFirmId = actorUserType == UserType.EXTERNAL && actor.activeProfile().firmId() != null
                ? actor.activeProfile().firmId()
                : null;

        boolean canViewExternalUsers = actor.activeProfile().appRoles().stream()
                .flatMap(role -> role.permissions().stream())
                .anyMatch(permission -> permission == Permission.VIEW_EXTERNAL_USER);

        boolean canViewInternalUsers = actorUserType == UserType.INTERNAL && actor.activeProfile().appRoles().stream()
                .flatMap(role -> role.permissions().stream())
                .anyMatch(permission -> permission == Permission.VIEW_INTERNAL_USER);

        UserSearchCriteria enrichedCriteria = new UserSearchCriteria(criteria.pageNumber(), criteria.pageSize(),
                criteria.sortBy(), criteria.user(), criteria.emailQuery(), criteria.firm(), criteria.firmId(), criteria.appId(),
                criteria.appEntraClientId(), criteria.appRoleId(), criteria.userType(), criteria.userAccountStatus(),
                criteria.neverActivatedFilter(), criteria.multiFirmUsersFilter(), criteria.firmAdminFilter(),
                actorUserType == UserType.INTERNAL,
                actorUserType == UserType.EXTERNAL, actorFirmId, canViewExternalUsers, canViewInternalUsers);

        int pageNumber = enrichedCriteria.pageNumber() == null ? 0 : enrichedCriteria.pageNumber();
        int pageSize = enrichedCriteria.pageSize() == null ? 20 : enrichedCriteria.pageSize();
        pageSize = Math.min(pageSize, 100);

        // Sorting is validated and applied as an ORDER BY inside the specification (consistent
        // with the /api/v1/queries/user-profiles search), so the pageable itself stays unsorted.
        Pageable pageable = PageRequest.of(pageNumber, pageSize);
        Page<EntraUserDto> page = queryService.searchUsers(enrichedCriteria, pageable);

        return userViewMapper.mapToUserProfileQueryPage(page);
    }
}

