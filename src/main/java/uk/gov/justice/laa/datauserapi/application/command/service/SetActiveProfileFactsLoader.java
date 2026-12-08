package uk.gov.justice.laa.datauserapi.application.command.service;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import uk.gov.justice.laa.datauserapi.application.command.dto.SetActiveProfileFacts;
import uk.gov.justice.laa.datauserapi.application.command.mapper.SetActiveProfileFactsMapper;
import uk.gov.justice.laa.datauserapi.application.command.shared.repository.EntraUserCommandRepository;
import uk.gov.justice.laa.datauserapi.application.command.shared.repository.UserProfileCommandRepository;
import uk.gov.justice.laa.datauserapi.application.command.userprofile.SetActiveProfileCommand;
import uk.gov.justice.laa.datauserapi.entity.EntraUser;
import uk.gov.justice.laa.datauserapi.entity.UserProfile;
import uk.gov.justice.laa.datauserapi.exception.UserNotFoundException;

import java.util.List;

/**
 * Loads the facts an active-profile switch is authorized against, without taking any row lock,
 * so the subsequent OPA/legacy recheck never runs while a transaction or lock is held.
 */
@Service
public class SetActiveProfileFactsLoader {

    private final EntraUserCommandRepository entraUserCommandRepository;
    private final UserProfileCommandRepository userProfileCommandRepository;

    public SetActiveProfileFactsLoader(
            EntraUserCommandRepository entraUserCommandRepository,
            UserProfileCommandRepository userProfileCommandRepository) {
        this.entraUserCommandRepository = entraUserCommandRepository;
        this.userProfileCommandRepository = userProfileCommandRepository;
    }

    @Transactional(readOnly = true, propagation = Propagation.NOT_SUPPORTED)
    public SetActiveProfileFacts load(SetActiveProfileCommand command) {
        EntraUser user = entraUserCommandRepository.findByEntraOid(command.userEntraObjectId().toString())
                .orElseThrow(() -> new UserNotFoundException(command.userEntraObjectId()));
        List<UserProfile> profiles = userProfileCommandRepository.findAllByEntraUser(user);
        return SetActiveProfileFactsMapper.toFacts(command, user, profiles);
    }
}
