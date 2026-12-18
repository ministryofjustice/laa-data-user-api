package uk.gov.justice.laa.datauserapi.application.command.service;

import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;
import uk.gov.justice.laa.datauserapi.application.command.dto.CreateUserProfileRoleAssignmentContext;
import uk.gov.justice.laa.datauserapi.application.command.policy.CreateUserProfileRoleAssignmentPolicy;
import uk.gov.justice.laa.datauserapi.application.command.shared.repository.AppRoleCommandRepository;
import uk.gov.justice.laa.datauserapi.application.command.userprofile.CreateUserProfileCommand;
import uk.gov.justice.laa.datauserapi.entity.AppRole;
import uk.gov.justice.laa.datauserapi.entity.RoleAssignment;
import uk.gov.justice.laa.datauserapi.security.rbac.AuthorizationPolicy;
import uk.gov.justice.laa.datauserapi.security.rbac.AuthorizationPolicyInputResolver;

import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

@Component
public class CreateUserProfileRoleAssignmentPolicyInputResolver
        implements AuthorizationPolicyInputResolver<CreateUserProfileCommand, CreateUserProfileRoleAssignmentContext> {

    private final AppRoleCommandRepository appRoleRepository;

    public CreateUserProfileRoleAssignmentPolicyInputResolver(AppRoleCommandRepository appRoleRepository) {
        this.appRoleRepository = appRoleRepository;
    }

    @Override
    public Class<? extends AuthorizationPolicy<CreateUserProfileRoleAssignmentContext>> policyType() {
        return CreateUserProfileRoleAssignmentPolicy.class;
    }

    @Override
    public Class<CreateUserProfileCommand> messageType() {
        return CreateUserProfileCommand.class;
    }

    @Override
    @Transactional(readOnly = true)
    public CreateUserProfileRoleAssignmentContext resolve(CreateUserProfileCommand command) {
        Set<UUID> roleIds = new HashSet<>(command.appRoleIds() == null ? List.of() : command.appRoleIds());
        if (roleIds.isEmpty()) {
            return new CreateUserProfileRoleAssignmentContext(Map.of());
        }
        // Disabled assigning apps are kept as empty sets so a restricted role is never treated as unrestricted.
        Map<UUID, Set<UUID>> eligibleAssigners = appRoleRepository
                .findAssignmentRestrictionsByAssignableRoleIds(roleIds).stream()
                .collect(Collectors.groupingBy(
                        assignment -> assignment.getAssignableRole().getId(),
                        Collectors.mapping(RoleAssignment::getAssigningRole, Collectors.filtering(
                                assigningRole -> assigningRole.getApp() != null && assigningRole.getApp().isEnabled(),
                                Collectors.mapping(AppRole::getId, Collectors.toSet())))));
        return new CreateUserProfileRoleAssignmentContext(eligibleAssigners);
    }
}
