package uk.gov.justice.laa.datauserapi.contracts.response;

import java.util.List;

import uk.gov.justice.laa.datauserapi.contracts.dto.AssignableAppRoleView;

public record AssignableAppRoleViewList(
        List<AssignableAppRoleView> items
) {}
