package uk.gov.justice.laa.datauserapi.application.command.service;

import static net.logstash.logback.argument.StructuredArguments.kv;

import jakarta.persistence.EntityManager;
import jakarta.persistence.LockModeType;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import uk.gov.justice.laa.datauserapi.application.command.ccms.CreatedProfileCcmsSyncEvent;
import uk.gov.justice.laa.datauserapi.application.command.shared.repository.AppRoleCommandRepository;
import uk.gov.justice.laa.datauserapi.application.command.shared.repository.EntraUserCommandRepository;
import uk.gov.justice.laa.datauserapi.application.command.shared.repository.FirmCommandRepository;
import uk.gov.justice.laa.datauserapi.application.command.shared.repository.OfficeCommandRepository;
import uk.gov.justice.laa.datauserapi.application.command.shared.repository.UserProfileCommandRepository;
import uk.gov.justice.laa.datauserapi.application.command.userprofile.CreateUserProfileCommand;
import uk.gov.justice.laa.datauserapi.contracts.domain.FirmType;
import uk.gov.justice.laa.datauserapi.contracts.domain.UserProfileSilasStatus;
import uk.gov.justice.laa.datauserapi.contracts.domain.UserProfileStatus;
import uk.gov.justice.laa.datauserapi.contracts.domain.UserType;
import uk.gov.justice.laa.datauserapi.contracts.response.CreateUserProfileResult;
import uk.gov.justice.laa.datauserapi.client.ts.TechServicesClient;
import uk.gov.justice.laa.datauserapi.dto.AuthenticatedEntraUser;
import uk.gov.justice.laa.datauserapi.dto.AuthenticatedUserProfile;
import uk.gov.justice.laa.datauserapi.entity.AppRole;
import uk.gov.justice.laa.datauserapi.entity.EntraUser;
import uk.gov.justice.laa.datauserapi.entity.Firm;
import uk.gov.justice.laa.datauserapi.entity.Office;
import uk.gov.justice.laa.datauserapi.entity.UserProfile;
import uk.gov.justice.laa.datauserapi.exception.FirmNotFoundException;
import uk.gov.justice.laa.datauserapi.exception.UserNotFoundException;
import uk.gov.justice.laa.datauserapi.exception.UserProfileAssignmentException;
import uk.gov.justice.laa.datauserapi.exception.UserProfileCreationConflictException;

import java.time.LocalDateTime;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import java.util.stream.Stream;

@Slf4j
@Service
public class CreateUserProfileService {

    private final EntraUserCommandRepository userRepository;
    private final UserProfileCommandRepository profileRepository;
    private final FirmCommandRepository firmRepository;
    private final AppRoleCommandRepository appRoleRepository;
    private final OfficeCommandRepository officeRepository;
    private final TechServicesClient techServicesClient;
    private final EntityManager entityManager;
    private final ApplicationEventPublisher eventPublisher;

    public CreateUserProfileService(
            EntraUserCommandRepository userRepository,
            UserProfileCommandRepository profileRepository,
            FirmCommandRepository firmRepository,
            AppRoleCommandRepository appRoleRepository,
            OfficeCommandRepository officeRepository,
            TechServicesClient techServicesClient,
            EntityManager entityManager,
            ApplicationEventPublisher eventPublisher) {
        this.userRepository = userRepository;
        this.profileRepository = profileRepository;
        this.firmRepository = firmRepository;
        this.appRoleRepository = appRoleRepository;
        this.officeRepository = officeRepository;
        this.techServicesClient = techServicesClient;
        this.entityManager = entityManager;
        this.eventPublisher = eventPublisher;
    }

    public CreateUserProfileResult create(CreateUserProfileCommand command, AuthenticatedEntraUser actor) {
        EntraUser user = userRepository.findByEntraOidForUpdate(command.userEntraObjectId().toString())
                .orElseThrow(() -> new UserNotFoundException(command.userEntraObjectId()));
        entityManager.refresh(user, LockModeType.PESSIMISTIC_WRITE);

        if (!user.isMultiFirmUser()) {
            throw new UserProfileCreationConflictException(
                    UserProfileCreationConflictException.Reason.USER_NOT_MULTI_FIRM);
        }

        Firm firm = firmRepository.findEnabledByIdForUpdate(command.firmId())
                .orElseThrow(() -> new FirmNotFoundException(command.firmId().toString()));
        List<UserProfile> existingProfiles = profileRepository.findProfilesWithRolesByUserId(user.getId());
        if (existingProfiles.stream().anyMatch(profile -> profile.getFirm() != null
                && command.firmId().equals(profile.getFirm().getId()))) {
            throw new UserProfileCreationConflictException(
                    UserProfileCreationConflictException.Reason.DUPLICATE_PROFILE);
        }

        List<AppRole> roles = loadAndValidateRoles(command, actor, firm);
        Set<Office> offices = loadAndValidateOffices(command, firm);
        boolean unrestrictedOfficeAccess = Boolean.TRUE.equals(command.unrestrictedOfficeAccess());
        boolean legacySyncRequired = roles.stream().anyMatch(AppRole::isLegacySync);

        if (!roles.isEmpty()) {
            Set<String> securityGroupIds = Stream.concat(
                            existingProfiles.stream()
                                    .filter(profile -> profile.getAppRoles() != null)
                                    .flatMap(profile -> profile.getAppRoles().stream()),
                            roles.stream())
                    .map(AppRole::getApp)
                    .map(app -> app.getSecurityGroupOid())
                    .collect(Collectors.toSet());
            techServicesClient.updateRoleAssignment(user.getEntraOid(), securityGroupIds);
            logIfLocalCommitFails(command, securityGroupIds.size());
        }

        UserProfile profile = UserProfile.builder()
                .createdDate(LocalDateTime.now())
                .createdBy(actor.entraOid())
                .activeProfile(false)
                .userType(UserType.EXTERNAL)
                .entraUser(user)
                .firm(firm)
                .legacyUserId(UUID.randomUUID())
                .appRoles(new HashSet<>(roles))
                .offices(new HashSet<>(offices))
                .userProfileStatus(user.getInvitationStatus() == null
                        || user.getInvitationStatus() != uk.gov.justice.laa.datauserapi.model.InvitationStatus.VERIFICATION_SUCCESS
                        ? UserProfileStatus.PENDING : UserProfileStatus.COMPLETE)
                .silasStatus(calculateSilasStatus(user, roles, offices, unrestrictedOfficeAccess))
                .lastCcmsSyncSuccessful(!legacySyncRequired)
                .unrestrictedOfficeAccess(unrestrictedOfficeAccess)
                .build();
        profileRepository.save(profile);

        if (legacySyncRequired) {
            eventPublisher.publishEvent(new CreatedProfileCcmsSyncEvent(profile.getId(), actor.entraOid()));
        }
        log.info("Created user profile",
                kv("userEntraObjectId", command.userEntraObjectId()),
                kv("userProfileId", profile.getId()),
                kv("firmId", command.firmId()),
                kv("actorEntraOid", actor.entraOid()),
                kv("initialRoleCount", roles.size()),
                kv("initialOfficeCount", offices.size()),
                kv("ccmsSyncRequired", legacySyncRequired));
        return CreateUserProfileResult.created(profile.getId());
    }

    private List<AppRole> loadAndValidateRoles(
            CreateUserProfileCommand command, AuthenticatedEntraUser actor, Firm firm) {
        List<UUID> roleIds = command.appRoleIds() == null ? List.of() : command.appRoleIds();
        if (roleIds.isEmpty()) {
            return List.of();
        }
        Set<UUID> uniqueRoleIds = new HashSet<>(roleIds);
        if (uniqueRoleIds.size() != roleIds.size()) {
            throw new UserProfileAssignmentException(UserProfileAssignmentException.Reason.INVALID_ROLE);
        }

        List<AppRole> roles = appRoleRepository.findAllWithAppsByIdIn(uniqueRoleIds);
        if (roles.size() != uniqueRoleIds.size()
                || roles.stream().anyMatch(role -> role.getApp() == null || !role.getApp().isEnabled())) {
            throw new UserProfileAssignmentException(UserProfileAssignmentException.Reason.INVALID_ROLE);
        }

        for (AppRole role : roles) {
            if (!allows(role.getUserTypeRestriction(), UserType.EXTERNAL)) {
                throw new UserProfileAssignmentException(
                        UserProfileAssignmentException.Reason.ROLE_USER_TYPE_RESTRICTION);
            }
            if (!allows(role.getFirmTypeRestriction(), firm.getType())) {
                throw new UserProfileAssignmentException(
                        UserProfileAssignmentException.Reason.ROLE_FIRM_TYPE_RESTRICTION);
            }
            if (role.getApp().getSecurityGroupOid() == null || role.getApp().getSecurityGroupOid().isBlank()) {
                throw new UserProfileAssignmentException(UserProfileAssignmentException.Reason.INVALID_ROLE);
            }
        }

        Set<UUID> actorRoleIds = actorRoleIds(actor);
        Map<UUID, Set<UUID>> restrictions = appRoleRepository
                .findAssignmentRestrictionsByAssignableRoleIds(uniqueRoleIds).stream()
                .collect(Collectors.groupingBy(
                        assignment -> assignment.getAssignableRole().getId(),
                        Collectors.mapping(assignment -> assignment.getAssigningRole().getId(), Collectors.toSet())));
        for (AppRole role : roles) {
            Set<UUID> assigningRoleIds = restrictions.get(role.getId());
            if (assigningRoleIds != null && assigningRoleIds.stream().noneMatch(actorRoleIds::contains)) {
                throw new UserProfileAssignmentException(
                        UserProfileAssignmentException.Reason.ROLE_ASSIGNMENT_RESTRICTION);
            }
        }
        return roles;
    }

    private Set<Office> loadAndValidateOffices(CreateUserProfileCommand command, Firm firm) {
        List<UUID> officeIds = command.officeIds() == null ? List.of() : command.officeIds();
        Set<UUID> uniqueOfficeIds = new HashSet<>(officeIds);
        if (uniqueOfficeIds.size() != officeIds.size()) {
            throw new UserProfileAssignmentException(UserProfileAssignmentException.Reason.INVALID_OFFICE);
        }
        if (Boolean.TRUE.equals(command.unrestrictedOfficeAccess()) && !officeIds.isEmpty()) {
            throw new UserProfileAssignmentException(
                    UserProfileAssignmentException.Reason.CONFLICTING_OFFICE_ACCESS);
        }
        Set<Office> offices = new HashSet<>(officeRepository.findAllById(uniqueOfficeIds));
        if (offices.size() != uniqueOfficeIds.size()) {
            throw new UserProfileAssignmentException(UserProfileAssignmentException.Reason.INVALID_OFFICE);
        }
        if (offices.stream().anyMatch(office -> office.getFirm() == null
                || !firm.getId().equals(office.getFirm().getId()))) {
            throw new UserProfileAssignmentException(
                    UserProfileAssignmentException.Reason.OFFICE_OUTSIDE_FIRM);
        }
        return offices;
    }

    private Set<UUID> actorRoleIds(AuthenticatedEntraUser actor) {
        AuthenticatedUserProfile activeProfile = actor == null ? null : actor.activeProfile();
        if (activeProfile == null || activeProfile.appRoles() == null) {
            return Set.of();
        }
        return activeProfile.appRoles().stream()
                .filter(java.util.Objects::nonNull)
                .map(role -> role.id())
                .filter(java.util.Objects::nonNull)
                .collect(Collectors.toSet());
    }

    private boolean allows(UserType[] restrictions, UserType type) {
        return restrictions == null || restrictions.length == 0 || Arrays.asList(restrictions).contains(type);
    }

    private boolean allows(FirmType[] restrictions, FirmType type) {
        return restrictions == null || restrictions.length == 0 || Arrays.asList(restrictions).contains(type);
    }

    private UserProfileSilasStatus calculateSilasStatus(
            EntraUser user, List<AppRole> roles, Set<Office> offices, boolean unrestrictedOfficeAccess) {
        if (user.getInvitationStatus() != uk.gov.justice.laa.datauserapi.model.InvitationStatus.VERIFICATION_SUCCESS) {
            return UserProfileSilasStatus.ACTIVATION_REQUIRED;
        }
        if (roles.isEmpty() || (!unrestrictedOfficeAccess && offices.isEmpty())) {
            return UserProfileSilasStatus.NO_ACCESS_ASSIGNED;
        }
        return UserProfileSilasStatus.COMPLETE;
    }

    private void logIfLocalCommitFails(CreateUserProfileCommand command, int securityGroupCount) {
        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
            @Override
            public void afterCompletion(int status) {
                if (status != STATUS_COMMITTED) {
                    log.error("Tech Services roles were updated but the local profile transaction did not commit",
                            kv("event", "tech_services_role_sync_reconciliation_required"),
                            kv("userEntraObjectId", command.userEntraObjectId()),
                            kv("firmId", command.firmId()),
                            kv("securityGroupCount", securityGroupCount));
                }
            }
        });
    }
}
