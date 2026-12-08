package uk.gov.justice.laa.datauserapi.application.command.service;

import static net.logstash.logback.argument.StructuredArguments.kv;

import jakarta.persistence.EntityManager;
import jakarta.persistence.LockModeType;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import uk.gov.justice.laa.datauserapi.application.command.ccms.CreatedProfileCcmsSyncEvent;
import uk.gov.justice.laa.datauserapi.application.command.shared.repository.AppRoleCommandRepository;
import uk.gov.justice.laa.datauserapi.application.command.shared.repository.EntraUserCommandRepository;
import uk.gov.justice.laa.datauserapi.application.command.shared.repository.FirmCommandRepository;
import uk.gov.justice.laa.datauserapi.application.command.shared.repository.OfficeCommandRepository;
import uk.gov.justice.laa.datauserapi.application.command.shared.repository.UserProfileCommandRepository;
import uk.gov.justice.laa.datauserapi.application.command.userprofile.CreateUserProfileCommand;
import uk.gov.justice.laa.datauserapi.contracts.domain.UserProfileSilasStatus;
import uk.gov.justice.laa.datauserapi.contracts.domain.UserProfileStatus;
import uk.gov.justice.laa.datauserapi.contracts.domain.UserType;
import uk.gov.justice.laa.datauserapi.contracts.response.CreateUserProfileResult;
import uk.gov.justice.laa.datauserapi.entity.AppRole;
import uk.gov.justice.laa.datauserapi.entity.EntraUser;
import uk.gov.justice.laa.datauserapi.entity.Firm;
import uk.gov.justice.laa.datauserapi.entity.Office;
import uk.gov.justice.laa.datauserapi.entity.UserProfile;
import uk.gov.justice.laa.datauserapi.exception.FirmNotFoundException;
import uk.gov.justice.laa.datauserapi.exception.UserNotFoundException;
import uk.gov.justice.laa.datauserapi.exception.UserProfileAssignmentException;
import uk.gov.justice.laa.datauserapi.exception.UserProfileCreationConflictException;
import uk.gov.justice.laa.datauserapi.model.InvitationStatus;

import java.time.LocalDateTime;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;

/**
 * Short local transaction that saves a profile after Tech Services has been updated. It re-checks the
 * state that concurrent requests can change while holding the user and firm locks, and makes no remote calls.
 */
@Slf4j
@Service
public class CreateUserProfilePersistenceService {

    private final EntraUserCommandRepository userRepository;
    private final UserProfileCommandRepository profileRepository;
    private final FirmCommandRepository firmRepository;
    private final AppRoleCommandRepository appRoleRepository;
    private final OfficeCommandRepository officeRepository;
    private final EntityManager entityManager;
    private final ApplicationEventPublisher eventPublisher;

    public CreateUserProfilePersistenceService(
            EntraUserCommandRepository userRepository,
            UserProfileCommandRepository profileRepository,
            FirmCommandRepository firmRepository,
            AppRoleCommandRepository appRoleRepository,
            OfficeCommandRepository officeRepository,
            EntityManager entityManager,
            ApplicationEventPublisher eventPublisher) {
        this.userRepository = userRepository;
        this.profileRepository = profileRepository;
        this.firmRepository = firmRepository;
        this.appRoleRepository = appRoleRepository;
        this.officeRepository = officeRepository;
        this.entityManager = entityManager;
        this.eventPublisher = eventPublisher;
    }

    @Transactional
    public CreateUserProfileResult save(CreateUserProfileCommand command, String actorEntraOid) {
        EntraUser user = userRepository.findByEntraOidForUpdate(command.userEntraObjectId().toString())
                .orElseThrow(() -> new UserNotFoundException(command.userEntraObjectId()));
        entityManager.refresh(user, LockModeType.PESSIMISTIC_WRITE);
        if (!user.isMultiFirmUser()) {
            throw new UserProfileCreationConflictException(
                    UserProfileCreationConflictException.Reason.USER_NOT_MULTI_FIRM);
        }
        Firm firm = firmRepository.findEnabledByIdForUpdate(command.firmId())
                .orElseThrow(() -> new FirmNotFoundException(command.firmId().toString()));
        if (profileRepository.findProfilesWithRolesByUserId(user.getId()).stream()
                .anyMatch(profile -> profile.getFirm() != null && firm.getId().equals(profile.getFirm().getId()))) {
            throw new UserProfileCreationConflictException(
                    UserProfileCreationConflictException.Reason.DUPLICATE_PROFILE);
        }

        List<AppRole> roles = loadRoles(command);
        Set<Office> offices = loadOffices(command);
        boolean unrestrictedOfficeAccess = Boolean.TRUE.equals(command.unrestrictedOfficeAccess());
        boolean legacySyncRequired = roles.stream().anyMatch(AppRole::isLegacySync);
        boolean verified = user.getInvitationStatus() == InvitationStatus.VERIFICATION_SUCCESS;

        UserProfile profile = UserProfile.builder()
                .createdDate(LocalDateTime.now())
                .createdBy(actorEntraOid)
                .activeProfile(false)
                .userType(UserType.EXTERNAL)
                .entraUser(user)
                .firm(firm)
                .legacyUserId(UUID.randomUUID())
                .appRoles(new HashSet<>(roles))
                .offices(new HashSet<>(offices))
                .userProfileStatus(verified ? UserProfileStatus.COMPLETE : UserProfileStatus.PENDING)
                .silasStatus(silasStatus(verified, roles, offices, unrestrictedOfficeAccess))
                .lastCcmsSyncSuccessful(!legacySyncRequired)
                .unrestrictedOfficeAccess(unrestrictedOfficeAccess)
                .build();
        profileRepository.save(profile);

        if (legacySyncRequired) {
            eventPublisher.publishEvent(new CreatedProfileCcmsSyncEvent(profile.getId(), actorEntraOid));
        }
        log.info("Created user profile",
                kv("userEntraObjectId", command.userEntraObjectId()),
                kv("userProfileId", profile.getId()),
                kv("firmId", command.firmId()),
                kv("actorEntraOid", actorEntraOid),
                kv("initialRoleCount", roles.size()),
                kv("initialOfficeCount", offices.size()),
                kv("ccmsSyncRequired", legacySyncRequired));
        return CreateUserProfileResult.created(profile.getId());
    }

    private List<AppRole> loadRoles(CreateUserProfileCommand command) {
        Set<UUID> roleIds = new HashSet<>(command.appRoleIds() == null ? List.of() : command.appRoleIds());
        if (roleIds.isEmpty()) {
            return List.of();
        }
        List<AppRole> roles = appRoleRepository.findAllWithAppsByIdIn(roleIds);
        if (roles.size() != roleIds.size()) {
            throw new UserProfileAssignmentException(UserProfileAssignmentException.Reason.INVALID_ROLE);
        }
        return roles;
    }

    private Set<Office> loadOffices(CreateUserProfileCommand command) {
        Set<UUID> officeIds = new HashSet<>(command.officeIds() == null ? List.of() : command.officeIds());
        Set<Office> offices = new HashSet<>(officeRepository.findAllById(officeIds));
        if (offices.size() != officeIds.size()) {
            throw new UserProfileAssignmentException(UserProfileAssignmentException.Reason.INVALID_OFFICE);
        }
        return offices;
    }

    private UserProfileSilasStatus silasStatus(
            boolean verified, List<AppRole> roles, Set<Office> offices, boolean unrestrictedOfficeAccess) {
        if (!verified) {
            return UserProfileSilasStatus.ACTIVATION_REQUIRED;
        }
        if (roles.isEmpty() || (!unrestrictedOfficeAccess && offices.isEmpty())) {
            return UserProfileSilasStatus.NO_ACCESS_ASSIGNED;
        }
        return UserProfileSilasStatus.COMPLETE;
    }
}
