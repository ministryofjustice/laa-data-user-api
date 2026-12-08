package uk.gov.justice.laa.datauserapi.application.command.service;

import static net.logstash.logback.argument.StructuredArguments.kv;

import jakarta.persistence.EntityManager;
import jakarta.persistence.LockModeType;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import uk.gov.justice.laa.datauserapi.application.command.dto.SetActiveProfileFacts;
import uk.gov.justice.laa.datauserapi.application.command.mapper.SetActiveProfileFactsMapper;
import uk.gov.justice.laa.datauserapi.application.command.shared.repository.EntraUserCommandRepository;
import uk.gov.justice.laa.datauserapi.application.command.shared.repository.UserProfileCommandRepository;
import uk.gov.justice.laa.datauserapi.application.command.userprofile.SetActiveProfileCommand;
import uk.gov.justice.laa.datauserapi.contracts.response.CommandResult;
import uk.gov.justice.laa.datauserapi.dto.AuthenticatedEntraUser;
import uk.gov.justice.laa.datauserapi.entity.EntraUser;
import uk.gov.justice.laa.datauserapi.entity.UserProfile;
import uk.gov.justice.laa.datauserapi.exception.ActiveProfileConflictException;
import uk.gov.justice.laa.datauserapi.exception.UserNotFoundException;
import uk.gov.justice.laa.datauserapi.exception.UserProfileNotFoundException;

import java.util.List;

/**
 * Applies the active-profile switch in its own short, row-locked transaction. The facts are
 * re-read under the lock and compared against the facts the authorization decision was made
 * against (taken before this transaction opened); a mismatch means the decision is stale and the
 * write is rejected rather than applied, instead of trusting a decision that may no longer hold.
 */
@Slf4j
@Service
public class SetActiveProfileWriteService {

    private final EntraUserCommandRepository entraUserCommandRepository;
    private final UserProfileCommandRepository userProfileCommandRepository;
    private final EntityManager entityManager;

    public SetActiveProfileWriteService(
            EntraUserCommandRepository entraUserCommandRepository,
            UserProfileCommandRepository userProfileCommandRepository,
            EntityManager entityManager) {
        this.entraUserCommandRepository = entraUserCommandRepository;
        this.userProfileCommandRepository = userProfileCommandRepository;
        this.entityManager = entityManager;
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public CommandResult apply(SetActiveProfileCommand command, AuthenticatedEntraUser actor, SetActiveProfileFacts expected) {
        EntraUser user = entraUserCommandRepository.findByEntraOidForUpdate(command.userEntraObjectId().toString())
                .orElseThrow(() -> new UserNotFoundException(command.userEntraObjectId()));
        List<UserProfile> profiles = userProfileCommandRepository.findRefreshProfilesForUpdate(List.of(user.getId()));
        // The request-scoped persistence context may contain profiles read before the locks were acquired.
        profiles.forEach(profile -> entityManager.refresh(profile, LockModeType.PESSIMISTIC_WRITE));

        SetActiveProfileFacts current = SetActiveProfileFactsMapper.toFacts(command, user, profiles);
        if (!current.equals(expected)) {
            throw new ActiveProfileConflictException();
        }

        UserProfile requestedProfile = profiles.stream()
                .filter(profile -> profile.getId().equals(command.userProfileId())
                        && profile.getEntraUser().getId().equals(user.getId()))
                .findFirst()
                .orElseThrow(() -> new UserProfileNotFoundException(command.userProfileId()));

        boolean changed = false;
        for (UserProfile profile : profiles) {
            if (!profile.getEntraUser().getId().equals(user.getId())) {
                continue;
            }
            boolean shouldBeActive = profile.getId().equals(requestedProfile.getId());
            if (profile.isActiveProfile() != shouldBeActive) {
                profile.setActiveProfile(shouldBeActive);
                changed = true;
            }
        }
        if (changed) {
            userProfileCommandRepository.saveAll(profiles);
        }

        log.info("Set user active profile",
                kv("userEntraObjectId", command.userEntraObjectId()),
                kv("userProfileId", command.userProfileId()),
                kv("actorEntraOid", actor.entraOid()),
                kv("changed", changed));
        return CommandResult.success("Active profile set successfully");
    }
}
