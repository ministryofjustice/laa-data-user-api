package uk.gov.justice.laa.datauserapi.application.query.mapper;

import org.springframework.stereotype.Component;
import org.springframework.data.domain.Page;
import uk.gov.justice.laa.datauserapi.contracts.dto.PageMetadata;
import uk.gov.justice.laa.datauserapi.contracts.dto.AppRoleView;
import uk.gov.justice.laa.datauserapi.contracts.dto.OfficeView;
import uk.gov.justice.laa.datauserapi.contracts.response.UserAccountSummaryView;
import uk.gov.justice.laa.datauserapi.contracts.response.UserProfileDetailView;
import uk.gov.justice.laa.datauserapi.contracts.response.UserProfileQueryPage;
import uk.gov.justice.laa.datauserapi.contracts.response.UserProfileSummaryView;
import uk.gov.justice.laa.datauserapi.contracts.response.UserView;

import uk.gov.justice.laa.datauserapi.dto.AppRoleDto;
import uk.gov.justice.laa.datauserapi.dto.EntraUserDto;
import uk.gov.justice.laa.datauserapi.dto.OfficeDto;
import uk.gov.justice.laa.datauserapi.dto.UserProfileDto;
import uk.gov.justice.laa.datauserapi.exception.UserProfileNotFoundException;
import uk.gov.justice.laa.datauserapi.model.AppRoleUserType;
import uk.gov.justice.laa.datauserapi.contracts.domain.UserType;


import java.util.Arrays;
import java.util.List;
import java.util.UUID;

@Component
public class UserViewMapper {

    /**
     * Maps a page of user accounts to the profile-level summary shape shared with
     * {@code /api/v1/queries/user-profiles}, derived from each user's active profile
     * (or, failing that, their first profile).
     */
    public UserProfileQueryPage mapToUserProfileQueryPage(Page<EntraUserDto> page) {
        return new UserProfileQueryPage(
                page.getContent().stream().map(this::mapToUserProfileSummaryView).toList(),
                new PageMetadata(page.getNumber(), page.getSize(), page.getTotalElements(), page.getTotalPages()));
    }

    private UserProfileSummaryView mapToUserProfileSummaryView(EntraUserDto user) {
        UserProfileDto profile = user.getUserProfiles().stream()
                .filter(UserProfileDto::isActiveProfile)
                .findFirst()
                .or(() -> user.getUserProfiles().stream().findFirst())
                .orElse(null);

        String fullName = user.getFirstName() + " " + user.getLastName();

        if (profile == null) {
            return new UserProfileSummaryView(null, false, null, user.getEmail(), fullName, "", "",
                    user.isMultiFirmUser(), user.getUserAccountStatus(), null, false);
        }

        String firmName = profile.getFirm() == null ? "" : profile.getFirm().getName();
        String firmId = profile.getFirm() == null ? "" : profile.getFirm().getId().toString();

        return new UserProfileSummaryView(profile.getId(), profile.isActiveProfile(), profile.getUserType(),
                user.getEmail(), fullName, firmName, firmId, user.isMultiFirmUser(), user.getUserAccountStatus(),
                profile.getSilasStatus(), !profile.getAppRoles().isEmpty());
    }

    public UserView mapToUserView(EntraUserDto user) {
        var activeProfile = user.getUserProfiles().stream()
                .filter(UserProfileDto::isActiveProfile)
                .findFirst()
                .orElse(null);

        UserProfileDetailView profile;
        if (activeProfile != null) {
            profile = mapProfile(activeProfile);
        } else if (user.isMultiFirmUser()) {
            profile = mapMultifirmUserWithoutProfile();
        } else {
            throw UserProfileNotFoundException.activeProfileForUser(user.getEntraOid());
        }

        UserAccountSummaryView userAccount = new UserAccountSummaryView(
                user.getEntraOid(),
                user.getEmail(),
                user.getFirstName(),
                user.getLastName(),
                user.getUserAccountStatus(),
                user.isMultiFirmUser(),
                user.isMailOnly(),
                user.getLastSyncedOn(),
                user.getCreatedDate(),
                user.getLastModified(),
                user.getUserProfiles().size()
        );

        return new UserView(userAccount, profile);
    }

    private UserProfileDetailView mapMultifirmUserWithoutProfile() {
        return null;
    }

    private UserProfileDetailView mapProfile(UserProfileDto profile) {

        EntraUserDto user = profile.getEntraUser();

        List<AppRoleView> roles = profile.getAppRoles()
                .stream()
                .map(this::mapAppRole)
                .toList();

        List<OfficeView> offices = profile.getOffices()
                .stream()
                .map(this::mapOffice)
                .toList();

        String firmId = profile.getFirm() != null ? profile.getFirm().getId().toString() : null;
        String firmName = profile.getFirm() != null ? profile.getFirm().getName() : null;

        return new UserProfileDetailView(
                profile.getId(),
                profile.isActiveProfile(),
                profile.getUserType(),
                user.getEmail(),
                user.getFirstName() + " " + user.getLastName(),
                firmName,
                firmId,
                user.isMultiFirmUser(),
                user.getUserAccountStatus(),
                profile.getSilasStatus(),
                !roles.isEmpty(),

                UUID.fromString(user.getEntraOid()),
                profile.isUnrestrictedOfficeAccess(),
                profile.isLastCcmsSyncSuccessful(),
                roles,
                offices
        );
    }

    private AppRoleView mapAppRole(AppRoleDto role) {

        return new AppRoleView(
                role.getId(),
                role.getApp().getId(),
                role.getApp().getName(),
                role.getApp().getEntraAppId(),
                role.getName(),
                role.getDescription(),
                role.isAuthzRole(),
                role.getRoleIdentifier(),
                role.isLegacySync(),
                role.getOrdinal(),
                String.valueOf(mapUserTypeRestriction(role.getUserTypeRestriction())),
                role.getFirmTypeRestriction() == null
                        ? List.of()
                        : List.of(Arrays.toString(role.getFirmTypeRestriction()))
        );
    }

    private OfficeView mapOffice(OfficeDto office) {
        return new OfficeView(
                office.getId().toString(),
                office.getFirmId(),
                office.getAddress().getPostcode(),
                office.getAddress().getAddressLine1(),
                office.getAddress().getAddressLine2(),
                office.getAddress().getAddressLine3(),
                office.getAddress().getCity()
        );
    }

    private AppRoleUserType mapUserTypeRestriction(UserType[] restrictions) {

        if (restrictions == null || restrictions.length == 0) {
            return AppRoleUserType.BOTH;
        }

        boolean hasInternal = Arrays.stream(restrictions).anyMatch(type -> type == UserType.INTERNAL);
        boolean hasExternal = Arrays.stream(restrictions).anyMatch(type -> type == UserType.EXTERNAL);

        if (hasInternal && hasExternal) {
            return AppRoleUserType.BOTH;
        }
        if (hasInternal) {
            return AppRoleUserType.INTERNAL;
        }
        return AppRoleUserType.EXTERNAL;
    }
}

