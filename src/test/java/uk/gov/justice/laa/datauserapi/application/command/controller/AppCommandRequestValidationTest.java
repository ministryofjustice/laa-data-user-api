package uk.gov.justice.laa.datauserapi.application.command.controller;

import jakarta.validation.Validation;
import jakarta.validation.Validator;
import org.junit.jupiter.api.Test;
import uk.gov.justice.laa.datauserapi.contracts.request.AppOrdinalRequest;
import uk.gov.justice.laa.datauserapi.contracts.request.ReorderAppsRequest;
import uk.gov.justice.laa.datauserapi.contracts.request.UpdateAppRequest;

import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

class AppCommandRequestValidationTest {

    private final Validator validator = Validation.buildDefaultValidatorFactory().getValidator();

    @Test
    void updateAppRequest_requiresAppId() {
        assertThat(validator.validate(new UpdateAppRequest(null, "description", true)))
                .extracting(violation -> violation.getPropertyPath().toString())
                .containsExactly("appId");
    }

    @Test
    void updateAppRequest_rejectsBlankDescriptionButAllowsOmittedFields() {
        assertThat(validator.validate(new UpdateAppRequest(UUID.randomUUID(), "", true)))
                .extracting(violation -> violation.getPropertyPath().toString())
                .containsExactly("description");
        assertThat(validator.validate(new UpdateAppRequest(UUID.randomUUID(), null, null)))
                .isEmpty();
    }

    @Test
    void reorderAppsRequest_requiresAppOrdinalsButAllowsAnEmptyList() {
        assertThat(validator.validate(new ReorderAppsRequest(null)))
                .extracting(violation -> violation.getPropertyPath().toString())
                .containsExactly("appOrdinals");
        assertThat(validator.validate(new ReorderAppsRequest(List.of()))).isEmpty();
    }

    @Test
    void reorderAppsRequest_rejectsNegativeOrdinalsInNestedPairs() {
        assertThat(validator.validate(new ReorderAppsRequest(
                List.of(new AppOrdinalRequest(UUID.randomUUID(), -1)))))
                .extracting(violation -> violation.getPropertyPath().toString())
                .containsExactly("appOrdinals[0].ordinal");
    }
}
