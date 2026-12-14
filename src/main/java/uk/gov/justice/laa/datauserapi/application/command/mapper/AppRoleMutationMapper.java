package uk.gov.justice.laa.datauserapi.application.command.mapper;

import java.util.Arrays;
import java.util.Comparator;
import java.util.List;
import org.springframework.stereotype.Component;
import uk.gov.justice.laa.datauserapi.contracts.dto.AppRoleView;
import uk.gov.justice.laa.datauserapi.contracts.response.AppRoleViewList;
import uk.gov.justice.laa.datauserapi.entity.AppRole;
import uk.gov.justice.laa.datauserapi.model.AppRoleUserType;

@Component
public class AppRoleMutationMapper {
    public AppRoleViewList toViewList(List<AppRole> roles) {
        return new AppRoleViewList(roles.stream()
                .sorted(Comparator.comparing((AppRole role) -> role.getApp().getOrdinal())
                        .thenComparing(role -> role.getApp().getName())
                        .thenComparingInt(AppRole::getOrdinal)
                        .thenComparing(AppRole::getName)
                        .thenComparing(AppRole::getId))
                .map(this::toView)
                .toList());
    }

    private AppRoleView toView(AppRole role) {
        var app = role.getApp();
        return new AppRoleView(role.getId().toString(), app.getId().toString(), app.getName(), app.getEntraAppId(),
                role.getName(), role.getDescription(), role.isAuthzRole(), role.getRoleIdentifier(),
                role.isLegacySync(), role.getOrdinal(), userTypeRestriction(role.getUserTypeRestriction()),
                role.getFirmTypeRestriction() == null
                        ? List.of() : Arrays.stream(role.getFirmTypeRestriction()).map(Enum::name).toList());
    }

    private String userTypeRestriction(uk.gov.justice.laa.datauserapi.contracts.domain.UserType[] restrictions) {
        boolean internal = restrictions != null
                && Arrays.asList(restrictions).contains(uk.gov.justice.laa.datauserapi.contracts.domain.UserType.INTERNAL);
        boolean external = restrictions != null
                && Arrays.asList(restrictions).contains(uk.gov.justice.laa.datauserapi.contracts.domain.UserType.EXTERNAL);
        if (internal == external) {
            return AppRoleUserType.BOTH.name();
        }
        return internal ? AppRoleUserType.INTERNAL.name() : AppRoleUserType.EXTERNAL.name();
    }
}
