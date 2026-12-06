package uk.gov.justice.laa.datauserapi.application.query.service;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import uk.gov.justice.laa.datauserapi.application.query.mapper.ProfileTrialReadMapper;
import uk.gov.justice.laa.datauserapi.application.query.profiletrial.ProfileTrialQuery;
import uk.gov.justice.laa.datauserapi.application.shared.mapper.ProfileTrialRoleViewMapper;
import uk.gov.justice.laa.datauserapi.contracts.response.AssignableAppRoleViewList;
import uk.gov.justice.laa.datauserapi.contracts.response.UserProfileDetailView;
import uk.gov.justice.laa.datauserapi.contracts.response.UserProfileSummaryPage;
import uk.gov.justice.laa.datauserapi.security.opa.trial.ProfileTrialInput;
import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.Set;
import java.util.UUID;

@Service
@Transactional(readOnly = true, propagation = Propagation.NOT_SUPPORTED)
public class ProfileTrialQueryService {
    private final ProfileTrialReadMapper mapper;
    private final ProfileTrialRoleViewMapper roleMapper;

    public ProfileTrialQueryService(ProfileTrialReadMapper mapper,
                                    ProfileTrialRoleViewMapper roleMapper) {
        this.mapper = mapper;
        this.roleMapper = roleMapper;
    }

    public UserProfileSummaryPage search(ProfileTrialQuery query) {
        return mapper.search(query);
    }

    public UserProfileDetailView detail(ProfileTrialQuery query) {
        return mapper.detail(query);
    }

    public AssignableAppRoleViewList assignable(ProfileTrialQuery query) {
        ProfileTrialInput input = query.plan().input();
        Set<UUID> assignedRoleIds = input.target() == null ? Set.of() : input.target().roleIds();
        Set<UUID> roleIds = new LinkedHashSet<>(query.plan().decision().queryFilters().roleIds());
        roleIds.addAll(assignedRoleIds);
        return new AssignableAppRoleViewList(roleIds.stream()
                .map(input.roles()::get)
                .sorted(Comparator.comparing(ProfileTrialInput.Role::appName)
                        .thenComparingInt(ProfileTrialInput.Role::ordinal).thenComparing(ProfileTrialInput.Role::id))
                .map(role -> roleMapper.toAssignableView(role, assignedRoleIds.contains(role.id()))).toList());
    }
}
