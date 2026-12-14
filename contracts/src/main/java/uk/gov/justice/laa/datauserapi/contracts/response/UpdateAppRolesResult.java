package uk.gov.justice.laa.datauserapi.contracts.response;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonProperty;
import jakarta.validation.constraints.NotNull;

@JsonInclude(JsonInclude.Include.NON_NULL)
public record UpdateAppRolesResult(
        @NotNull @JsonProperty(value = "success", required = true) boolean success,
        @JsonProperty("message") String message,
        @JsonProperty("appRoles") AppRoleViewList appRoles
) {}
