package uk.gov.justice.laa.datauserapi.application.command.service;

import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;
import uk.gov.justice.laa.datauserapi.application.command.dto.DeleteUserProfileAuthorizationContext;
import uk.gov.justice.laa.datauserapi.application.command.policy.DeleteUserProfileAuthorizationPolicy;
import uk.gov.justice.laa.datauserapi.application.command.shared.repository.UserProfileCommandRepository;
import uk.gov.justice.laa.datauserapi.application.command.userprofile.DeleteUserProfileCommand;
import uk.gov.justice.laa.datauserapi.security.rbac.AuthorizationPolicy;
import uk.gov.justice.laa.datauserapi.security.rbac.AuthorizationPolicyInputResolver;

@Component
public class DeleteUserProfilePolicyInputResolver
        implements AuthorizationPolicyInputResolver<DeleteUserProfileCommand, DeleteUserProfileAuthorizationContext> {

    private final UserProfileCommandRepository repository;

    public DeleteUserProfilePolicyInputResolver(UserProfileCommandRepository repository) {
        this.repository = repository;
    }

    @Override
    public Class<? extends AuthorizationPolicy<DeleteUserProfileAuthorizationContext>> policyType() {
        return DeleteUserProfileAuthorizationPolicy.class;
    }

    @Override
    public Class<DeleteUserProfileCommand> messageType() {
        return DeleteUserProfileCommand.class;
    }

    @Override
    @Transactional(readOnly = true)
    public DeleteUserProfileAuthorizationContext resolve(DeleteUserProfileCommand command) {
        if (command == null || command.userProfileId() == null || command.userEntraObjectId() == null) {
            return DeleteUserProfileAuthorizationContext.missing();
        }
        return repository.findForDeleteProfileAuthorization(command.userProfileId())
                .map(profile -> new DeleteUserProfileAuthorizationContext(
                        true,
                        profile.getEntraUser().getEntraOid() != null
                                && profile.getEntraUser().getEntraOid()
                                .equalsIgnoreCase(command.userEntraObjectId().toString()),
                        profile.getUserType(),
                        profile.getFirm() == null ? null : profile.getFirm().getId()))
                .orElseGet(DeleteUserProfileAuthorizationContext::missing);
    }
}
