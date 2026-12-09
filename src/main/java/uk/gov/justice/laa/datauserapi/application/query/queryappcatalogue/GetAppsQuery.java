package uk.gov.justice.laa.datauserapi.application.query.queryappcatalogue;

import uk.gov.justice.laa.datauserapi.application.query.policy.OpaViewLaaAppMetadataPolicy;
import uk.gov.justice.laa.datauserapi.model.Permission;
import uk.gov.justice.laa.datauserapi.security.rbac.RequiresPermission;

@RequiresPermission(value = Permission.VIEW_LAA_APP_METADATA, policies = OpaViewLaaAppMetadataPolicy.class)
public record GetAppsQuery() implements AppCatalogueQuery {}
