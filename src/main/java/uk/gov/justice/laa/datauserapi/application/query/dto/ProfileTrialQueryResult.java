package uk.gov.justice.laa.datauserapi.application.query.dto;

import uk.gov.justice.laa.datauserapi.contracts.response.AssignableAppRoleViewList;
import uk.gov.justice.laa.datauserapi.contracts.response.UserProfileDetailView;
import uk.gov.justice.laa.datauserapi.contracts.response.UserProfileQueryPage;

public record ProfileTrialQueryResult(UserProfileQueryPage page, UserProfileDetailView detail,
                                      AssignableAppRoleViewList roles) {
}
