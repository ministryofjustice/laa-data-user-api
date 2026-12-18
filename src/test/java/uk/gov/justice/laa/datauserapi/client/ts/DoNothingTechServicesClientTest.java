package uk.gov.justice.laa.datauserapi.client.ts;

import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import uk.gov.justice.laa.datauserapi.dto.EntraUserDto;
import uk.gov.justice.laa.datauserapi.exception.TechServicesRoleAssignmentException;

import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class DoNothingTechServicesClientTest {

    private final DoNothingTechServicesClient client = new DoNothingTechServicesClient();
    private final EntraUserDto user = new EntraUserDto();

    @Test
    void reactivateReturnsSuccess() {
        assertThat(client.reactivateUser(user).isSuccess()).isTrue();
    }

    @Test
    void deactivateReturnsSuccess() {
        assertThat(client.deactivateUser(user, "reason").isSuccess()).isTrue();
    }

    @Test
    void deleteRoleAssignmentDoesNothing() {
        assertThatCode(() -> client.deleteRoleAssignment(user)).doesNotThrowAnyException();
    }

    @Test
    void roleAssignmentUpdateFailsWhenTechServicesCallsAreDisabled() {
        assertThatThrownBy(() -> client.updateRoleAssignment("entra-oid", Set.of("group-id")))
                .isInstanceOfSatisfying(TechServicesRoleAssignmentException.class,
                        ex -> assertThat(ex.status()).isEqualTo(HttpStatus.SERVICE_UNAVAILABLE));
    }
}
