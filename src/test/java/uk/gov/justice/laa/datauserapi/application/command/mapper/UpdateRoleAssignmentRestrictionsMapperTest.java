package uk.gov.justice.laa.datauserapi.application.command.mapper;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.Set;
import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import uk.gov.justice.laa.datauserapi.application.command.approle.UpdateRoleAssignmentRestrictionsCommand;
import uk.gov.justice.laa.datauserapi.contracts.request.UpdateRoleAssignmentRestrictionsRequest;

class UpdateRoleAssignmentRestrictionsMapperTest {

    private UpdateRoleAssignmentRestrictionsMapper mapper;

    @BeforeEach
    void setUp() {
        mapper = new UpdateRoleAssignmentRestrictionsMapper();
    }

    @Test
    void mapsAssignableRoleIdAndAssigningRoleIds() {
        UUID assignableRoleId = UUID.randomUUID();
        UUID assigningRoleId = UUID.randomUUID();
        UpdateRoleAssignmentRestrictionsRequest request =
                new UpdateRoleAssignmentRestrictionsRequest(assignableRoleId, Set.of(assigningRoleId));

        UpdateRoleAssignmentRestrictionsCommand command = mapper.toCommand(request);

        assertThat(command.assignableRoleId()).isEqualTo(assignableRoleId);
        assertThat(command.assigningRoleIds()).containsExactly(assigningRoleId);
    }

    @Test
    void mapsNullAssigningRoleIdsToEmptySet() {
        UUID assignableRoleId = UUID.randomUUID();
        UpdateRoleAssignmentRestrictionsRequest request =
                new UpdateRoleAssignmentRestrictionsRequest(assignableRoleId, null);

        UpdateRoleAssignmentRestrictionsCommand command = mapper.toCommand(request);

        assertThat(command.assignableRoleId()).isEqualTo(assignableRoleId);
        assertThat(command.assigningRoleIds()).isEmpty();
    }
}
