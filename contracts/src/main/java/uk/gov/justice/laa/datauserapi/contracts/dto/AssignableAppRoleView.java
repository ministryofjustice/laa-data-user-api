package uk.gov.justice.laa.datauserapi.contracts.dto;


import java.util.List;

/** Read model for a role in the assignable-roles response, flagging whether the profile already holds it. */
public record AssignableAppRoleView(
        String appRoleId,
        String appId,
        String appName,
        String appEntraClientId,
        String name,
        String description,
        boolean authzRole,
        String roleIdentifier,
        boolean legacySync,
        Integer ordinal,
        String appRoleUserTypeRestriction,
        List<String> firmTypeRestriction,
        boolean assigned
) {}
