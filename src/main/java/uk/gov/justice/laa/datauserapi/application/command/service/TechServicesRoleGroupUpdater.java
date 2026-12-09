package uk.gov.justice.laa.datauserapi.application.command.service;

import java.net.SocketTimeoutException;
import java.net.http.HttpTimeoutException;
import java.util.HashSet;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.TimeoutException;
import java.util.stream.Collectors;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import uk.gov.justice.laa.datauserapi.application.command.shared.repository.AppRoleCommandRepository;
import uk.gov.justice.laa.datauserapi.client.ts.TechServicesClient;
import uk.gov.justice.laa.datauserapi.entity.AppRole;
import uk.gov.justice.laa.datauserapi.entity.EntraUser;
import uk.gov.justice.laa.datauserapi.exception.RoleManagementDownstreamException;
import uk.gov.justice.laa.datauserapi.exception.TechServicesClientException;

@Service
public class TechServicesRoleGroupUpdater {
    private final AppRoleCommandRepository roleRepository;
    private final TechServicesClient techServicesClient;

    public TechServicesRoleGroupUpdater(AppRoleCommandRepository roleRepository,
                                        TechServicesClient techServicesClient) {
        this.roleRepository = roleRepository;
        this.techServicesClient = techServicesClient;
    }

    public void updateForRoleChange(EntraUser user, UUID profileId, Set<AppRole> updatedRoles) {
        Set<AppRole> otherProfileRoles = new HashSet<>(
                roleRepository.findRolesAcrossUserProfiles(user.getId(), profileId));
        Set<String> newGroups = securityGroups(otherProfileRoles, updatedRoles);
        try {
            techServicesClient.updateUserSecurityGroups(user.getEntraOid(), newGroups);
        } catch (TechServicesClientException ex) {
            throw downstreamFailure(ex);
        }
    }

    private Set<String> securityGroups(Set<AppRole> otherProfileRoles, Set<AppRole> profileRoles) {
        Set<AppRole> roles = new HashSet<>(otherProfileRoles);
        roles.addAll(profileRoles);
        return roles.stream()
                .filter(role -> !role.isAuthzRole())
                .map(role -> role.getApp().getSecurityGroupOid())
                .collect(Collectors.toSet());
    }

    private RoleManagementDownstreamException downstreamFailure(TechServicesClientException failure) {
        HttpStatus status = failure.getResponseEntity() == null ? null
                : HttpStatus.resolve(failure.getResponseEntity().getStatusCode().value());
        if (hasTimeout(failure) || status == HttpStatus.GATEWAY_TIMEOUT) {
            return new RoleManagementDownstreamException(HttpStatus.GATEWAY_TIMEOUT, failure);
        }
        if (status == HttpStatus.BAD_GATEWAY) {
            return new RoleManagementDownstreamException(HttpStatus.BAD_GATEWAY, failure);
        }
        if (status != null) {
            return new RoleManagementDownstreamException(
                    status.is5xxServerError() ? HttpStatus.SERVICE_UNAVAILABLE : HttpStatus.BAD_GATEWAY, failure);
        }
        return new RoleManagementDownstreamException(HttpStatus.SERVICE_UNAVAILABLE, failure);
    }

    private boolean hasTimeout(Throwable failure) {
        for (Throwable cause = failure; cause != null; cause = cause.getCause()) {
            if (cause instanceof SocketTimeoutException || cause instanceof HttpTimeoutException
                    || cause instanceof TimeoutException) {
                return true;
            }
        }
        return false;
    }
}
