package uk.gov.justice.laa.datauserapi.application.command.dto;

import uk.gov.justice.laa.datauserapi.contracts.response.UpdateAppRolesResult;

public record RoleMutationOutcome(UpdateAppRolesResult result, CcmsRoleChangeRequest ccmsRoleChange) {}
