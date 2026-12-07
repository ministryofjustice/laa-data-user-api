package uk.gov.justice.laa.datauserapi.application.command.service;

import static net.logstash.logback.argument.StructuredArguments.kv;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import uk.gov.justice.laa.datauserapi.application.command.approle.RoleAssignmentEdge;
import uk.gov.justice.laa.datauserapi.application.command.approle.UpdateRoleAssignmentRestrictionsCommand;
import uk.gov.justice.laa.datauserapi.application.command.shared.repository.AppRoleCommandRepository;
import uk.gov.justice.laa.datauserapi.application.command.shared.repository.RoleAssignmentCommandRepository;
import uk.gov.justice.laa.datauserapi.contracts.domain.UserType;
import uk.gov.justice.laa.datauserapi.contracts.response.CommandResult;
import uk.gov.justice.laa.datauserapi.dto.AuthenticatedEntraUser;
import uk.gov.justice.laa.datauserapi.entity.AppRole;
import uk.gov.justice.laa.datauserapi.entity.RoleAssignment;
import uk.gov.justice.laa.datauserapi.exception.AppRoleNotFoundException;
import uk.gov.justice.laa.datauserapi.exception.InvalidRequestException;

/**
 * Replaces the complete set of roles allowed to assign a given app role. All validation happens before any
 * mutation so a rejected request leaves the existing restriction set unchanged, and an identical resubmission
 * is a no-op.
 */
@Slf4j
@Service
public class RoleAssignmentRestrictionCommandService {

    private final AppRoleCommandRepository appRoleCommandRepository;
    private final RoleAssignmentCommandRepository roleAssignmentCommandRepository;

    public RoleAssignmentRestrictionCommandService(
            AppRoleCommandRepository appRoleCommandRepository,
            RoleAssignmentCommandRepository roleAssignmentCommandRepository) {
        this.appRoleCommandRepository = appRoleCommandRepository;
        this.roleAssignmentCommandRepository = roleAssignmentCommandRepository;
    }

    @Transactional
    public CommandResult updateRestrictions(UpdateRoleAssignmentRestrictionsCommand command, AuthenticatedEntraUser actor) {
        UUID targetId = command.assignableRoleId();
        AppRole targetRole = appRoleCommandRepository.findEligibleById(targetId)
                .orElseThrow(() -> new AppRoleNotFoundException(targetId));

        Set<UUID> desiredAssignerIds = command.assigningRoleIds() == null
                ? Set.of()
                : new LinkedHashSet<>(command.assigningRoleIds());

        if (desiredAssignerIds.contains(targetId)) {
            throw new InvalidRequestException(InvalidRequestException.Reason.SELF_ASSIGNING_ROLE,
                    "A role cannot be permitted to assign itself: " + targetId);
        }

        List<AppRole> assigningRoles = loadEligibleAssigningRoles(desiredAssignerIds);
        rejectConflictingUserTypeRestrictions(targetRole, assigningRoles);
        rejectCyclicRestrictions(targetId, desiredAssignerIds);

        Set<UUID> currentAssignerIds = roleAssignmentCommandRepository.findByAssignableRole_Id(targetId).stream()
                .map(assignment -> assignment.getAssigningRole().getId())
                .collect(Collectors.toCollection(LinkedHashSet::new));

        if (currentAssignerIds.equals(desiredAssignerIds)) {
            return CommandResult.success("No change to role assignment restrictions for role " + targetId);
        }

        applyRestrictions(targetRole, assigningRoles);
        logChange(targetId, currentAssignerIds, desiredAssignerIds, actor);

        return CommandResult.success("Updated role assignment restrictions for role " + targetId);
    }

    private List<AppRole> loadEligibleAssigningRoles(Set<UUID> desiredAssignerIds) {
        if (desiredAssignerIds.isEmpty()) {
            return List.of();
        }

        List<AppRole> assigningRoles = appRoleCommandRepository.findAllEligibleById(desiredAssignerIds);
        if (assigningRoles.size() != desiredAssignerIds.size()) {
            Set<UUID> found = assigningRoles.stream().map(AppRole::getId).collect(Collectors.toSet());
            UUID missing = desiredAssignerIds.stream().filter(id -> !found.contains(id)).findFirst().orElseThrow();
            throw new AppRoleNotFoundException(missing);
        }
        return assigningRoles;
    }

    private void rejectConflictingUserTypeRestrictions(AppRole targetRole, List<AppRole> assigningRoles) {
        Set<UserType> targetRestriction = toSet(targetRole.getUserTypeRestriction());
        if (targetRestriction.isEmpty()) {
            return;
        }
        for (AppRole assigningRole : assigningRoles) {
            Set<UserType> assigningRestriction = toSet(assigningRole.getUserTypeRestriction());
            if (!assigningRestriction.isEmpty() && Collections.disjoint(targetRestriction, assigningRestriction)) {
                throw new InvalidRequestException(InvalidRequestException.Reason.CONFLICTING_USER_TYPE_RESTRICTION,
                        "Assigning role " + assigningRole.getId()
                                + " user type restriction conflicts with target role " + targetRole.getId());
            }
        }
    }

    private static Set<UserType> toSet(UserType[] restriction) {
        return restriction == null ? Set.of() : Set.of(restriction);
    }

    /**
     * A restriction is cyclic if the target role can already (directly or transitively) assign a candidate
     * assigning role: permitting that candidate to also assign the target would close a loop.
     */
    private void rejectCyclicRestrictions(UUID targetId, Set<UUID> desiredAssignerIds) {
        if (desiredAssignerIds.isEmpty()) {
            return;
        }

        Map<UUID, List<UUID>> assignsGraph = new HashMap<>();
        for (RoleAssignmentEdge edge : roleAssignmentCommandRepository.findAllEdges()) {
            assignsGraph.computeIfAbsent(edge.assigningRoleId(), k -> new ArrayList<>()).add(edge.assignableRoleId());
        }

        Set<UUID> reachableFromTarget = new HashSet<>();
        Deque<UUID> queue = new ArrayDeque<>(assignsGraph.getOrDefault(targetId, List.of()));
        while (!queue.isEmpty()) {
            UUID current = queue.poll();
            if (reachableFromTarget.add(current)) {
                queue.addAll(assignsGraph.getOrDefault(current, List.of()));
            }
        }

        for (UUID candidateId : desiredAssignerIds) {
            if (reachableFromTarget.contains(candidateId)) {
                throw new InvalidRequestException(InvalidRequestException.Reason.ROLE_ASSIGNMENT_CYCLE,
                        "Role " + candidateId + " assigning role " + targetId
                                + " would create an assignment cycle");
            }
        }
    }

    private void applyRestrictions(AppRole targetRole, List<AppRole> assigningRoles) {
        roleAssignmentCommandRepository.deleteByAssignableRole_Id(targetRole.getId());
        if (!assigningRoles.isEmpty()) {
            List<RoleAssignment> newRows = assigningRoles.stream()
                    .map(assigner -> RoleAssignment.builder().assigningRole(assigner).assignableRole(targetRole).build())
                    .toList();
            roleAssignmentCommandRepository.saveAll(newRows);
        }
    }

    private void logChange(UUID targetId, Set<UUID> previousAssignerIds, Set<UUID> newAssignerIds,
            AuthenticatedEntraUser actor) {
        Set<UUID> added = new HashSet<>(newAssignerIds);
        added.removeAll(previousAssignerIds);
        Set<UUID> removed = new HashSet<>(previousAssignerIds);
        removed.removeAll(newAssignerIds);

        log.info("Updated role assignment restrictions",
                kv("assignableRoleId", targetId),
                kv("addedAssigningRoleIds", added),
                kv("removedAssigningRoleIds", removed),
                kv("actorEntraOid", actor.entraOid()));
    }
}
