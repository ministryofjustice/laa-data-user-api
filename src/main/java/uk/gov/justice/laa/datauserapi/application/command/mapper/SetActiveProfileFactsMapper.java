package uk.gov.justice.laa.datauserapi.application.command.mapper;

import java.util.List;
import uk.gov.justice.laa.datauserapi.application.command.dto.SetActiveProfileContext;
import uk.gov.justice.laa.datauserapi.application.command.dto.SetActiveProfileFacts;
import uk.gov.justice.laa.datauserapi.application.command.userprofile.SetActiveProfileCommand;
import uk.gov.justice.laa.datauserapi.contracts.domain.UserType;
import uk.gov.justice.laa.datauserapi.entity.EntraUser;
import uk.gov.justice.laa.datauserapi.entity.UserProfile;

/** Builds the trusted {@link SetActiveProfileFacts} snapshot from loaded persistence entities. */
public final class SetActiveProfileFactsMapper {

    private SetActiveProfileFactsMapper() {
    }

    public static SetActiveProfileFacts toFacts(
            SetActiveProfileCommand command, EntraUser user, List<UserProfile> profiles) {
        SetActiveProfileContext context = profiles.stream()
                .filter(profile -> profile.getId().equals(command.userProfileId())
                        && profile.getEntraUser().getId().equals(user.getId()))
                .findFirst()
                .map(profile -> new SetActiveProfileContext(true, profile.getId(), user.getId(), true, profile.getUserType()))
                .orElseGet(SetActiveProfileContext::missing);
        boolean activeExternal = profiles.stream().anyMatch(profile -> profile.isActiveProfile()
                && profile.getUserType() == UserType.EXTERNAL
                && profile.getEntraUser().getId().equals(user.getId()));
        return new SetActiveProfileFacts(context, activeExternal, user.isMultiFirmUser());
    }
}
