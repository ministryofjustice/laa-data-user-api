package uk.gov.justice.laa.datauserapi.contracts.request;

import static org.assertj.core.api.Assertions.assertThat;

import jakarta.validation.Validation;
import jakarta.validation.Validator;
import org.junit.jupiter.api.Test;

import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.UUID;

class AppRoleRequestValidationTest {

    private final Validator validator = Validation.buildDefaultValidatorFactory().getValidator();
    private final UUID profileId = UUID.randomUUID();
    private final UUID appId = UUID.randomUUID();
    private final UUID roleId = UUID.randomUUID();

    @Test
    void assignRequiresProfileAndRolesButAllowsEmptyRoles() {
        assertThat(validator.validate(new AssignAppRolesRequest(null, null)))
                .extracting(violation -> violation.getPropertyPath().toString())
                .containsExactlyInAnyOrder("userProfileId", "appRoleIds");
        assertThat(validator.validate(new AssignAppRolesRequest(profileId, List.of()))).isEmpty();
        assertThat(validator.validate(new AssignAppRolesRequest(profileId, Arrays.asList(roleId, null)))).hasSize(1);
        assertThat(validator.validate(new AssignAppRolesRequest(profileId, Collections.nCopies(501, roleId)))).hasSize(1);
    }

    @Test
    void removeAllowsAbsentAndEmptySelectorsButRejectsNullElementsAndOversizedLists() {
        assertThat(validator.validate(new RemoveAppRolesRequest(profileId, null, null))).isEmpty();
        assertThat(validator.validate(new RemoveAppRolesRequest(profileId, List.of(), List.of()))).isEmpty();
        assertThat(validator.validate(new RemoveAppRolesRequest(null, null, null))).hasSize(1);
        assertThat(validator.validate(new RemoveAppRolesRequest(profileId, Arrays.asList(appId, null),
                Arrays.asList(roleId, null)))).hasSize(2);
        assertThat(validator.validate(new RemoveAppRolesRequest(profileId, Collections.nCopies(101, appId),
                Collections.nCopies(501, roleId)))).hasSize(2);
    }

    @Test
    void updateValidatesNestedAssignmentsAndAllowsEmptyLists() {
        assertThat(validator.validate(new UpdateAppRolesRequest(profileId, List.of()))).isEmpty();
        assertThat(validator.validate(new UpdateAppRolesRequest(profileId,
                List.of(new AppRoleAssignment(appId, List.of()))))).isEmpty();
        assertThat(validator.validate(new UpdateAppRolesRequest(null, null))).hasSize(2);
        assertThat(validator.validate(new UpdateAppRolesRequest(profileId,
                List.of(new AppRoleAssignment(null, null))))).hasSize(2);
        assertThat(validator.validate(new UpdateAppRolesRequest(profileId,
                Arrays.asList(new AppRoleAssignment(appId, Arrays.asList(roleId, null)), null)))).hasSize(2);
        assertThat(validator.validate(new UpdateAppRolesRequest(profileId,
                List.of(new AppRoleAssignment(appId, Collections.nCopies(101, roleId)))))).hasSize(1);
        assertThat(validator.validate(new UpdateAppRolesRequest(profileId,
                Collections.nCopies(101, new AppRoleAssignment(appId, List.of()))))).hasSize(1);
    }
}
