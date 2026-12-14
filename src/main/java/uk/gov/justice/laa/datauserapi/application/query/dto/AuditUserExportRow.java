package uk.gov.justice.laa.datauserapi.application.query.dto;

import com.fasterxml.jackson.annotation.JsonProperty;

/**
 * A single row of the User Access Audit CSV export.
 *
 * <p>Column names and order are the existing, preserved contract from the legacy export and must
 * not change without a corresponding spec/AC change: {@code Name, Email, Firm name, Firm ID,
 * Multi-firm, Provider Admin, App Access, SiLAS Account Status, Roles Assigned}.
 */
public record AuditUserExportRow(

        @JsonProperty(value = "Name", index = 0)
        String name,

        @JsonProperty(value = "Email", index = 1)
        String email,

        @JsonProperty(value = "Firm name", index = 2)
        String firmName,

        @JsonProperty(value = "Firm ID", index = 3)
        String firmId,

        @JsonProperty(value = "Multi-firm", index = 4)
        String multiFirm,

        @JsonProperty(value = "Provider Admin", index = 5)
        String providerAdmin,

        @JsonProperty(value = "App Access", index = 6)
        String appAccess,

        @JsonProperty(value = "SiLAS Account Status", index = 7)
        String silasAccountStatus,

        @JsonProperty(value = "Roles Assigned", index = 8)
        String rolesAssigned
) {
}
