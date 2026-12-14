package uk.gov.justice.laa.datauserapi.application.query.mapper;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.springframework.data.domain.PageImpl;
import uk.gov.justice.laa.datauserapi.application.query.dto.AuditStatusHistoryRow;
import uk.gov.justice.laa.datauserapi.application.query.dto.DeletedUserAuditRow;
import uk.gov.justice.laa.datauserapi.config.JacksonConfig;
import uk.gov.justice.laa.datauserapi.contracts.domain.UserAccountAuditStatus;
import uk.gov.justice.laa.datauserapi.contracts.response.AuditUserDetailView;
import uk.gov.justice.laa.datauserapi.contracts.response.DeletedUserAuditPage;
import uk.gov.justice.laa.datauserapi.contracts.response.DeletedUserAuditView;
import uk.gov.justice.laa.datauserapi.dto.EntraUserDto;

import java.time.LocalDateTime;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/** The published schema makes these properties optional but not nullable, so absent values must be omitted. */
class AuditResponseSerialisationTest {

    private final ObjectMapper objectMapper = new JacksonConfig().objectMapper();
    private final AuditQueryMapper mapper = new AuditQueryMapper();

    @Test
    void detailOmitsAbsentLoginDateInviteStatusAndActivationReasons() throws Exception {
        EntraUserDto user = EntraUserDto.builder().entraOid("oid").email("a@b.test").build();
        AuditStatusHistoryRow activation = new AuditStatusHistoryRow("oid", UserAccountAuditStatus.ACTIVATED,
                LocalDateTime.now(), "actor", null, null);

        AuditUserDetailView view = mapper.toDetailView(user, List.of(), 0, List.of(activation));
        JsonNode json = objectMapper.readTree(objectMapper.writeValueAsString(view));

        assertThat(json.get("entraUser").has("lastLoginDate")).isFalse();
        assertThat(json.get("entraUser").has("entraInviteStatus")).isFalse();
        JsonNode history = json.get("accountStatusHistory").get(0);
        assertThat(history.get("statusChange").asText()).isEqualTo("ACTIVATED");
        assertThat(history.has("deactivateReason")).isFalse();
        assertThat(history.has("deactivateReasonLabel")).isFalse();
    }

    @Test
    void deletedUserOmitsAbsentEmailNameAndReason() throws Exception {
        DeletedUserAuditRow row = new DeletedUserAuditRow(null, null, "actor", LocalDateTime.now(), null, null);

        DeletedUserAuditPage page = mapper.toDeletedPage(new PageImpl<>(List.of(row)));
        JsonNode item = objectMapper.readTree(objectMapper.writeValueAsString(page)).get("items").get(0);

        assertThat(item.get("deletedBy").asText()).isEqualTo("actor");
        assertThat(item.has("email")).isFalse();
        assertThat(item.has("name")).isFalse();
        assertThat(item.has("deleteReason")).isFalse();
        assertThat(item.has("deleteReasonLabel")).isFalse();
    }

    @Test
    void deletedUserOmitsAbsentNameAndReason() throws Exception {
        DeletedUserAuditView view = new DeletedUserAuditView("oid", null, "a@b.test", "actor", LocalDateTime.now(),
                null, "Left firm");

        JsonNode json = objectMapper.readTree(objectMapper.writeValueAsString(view));

        assertThat(json.has("name")).isFalse();
        assertThat(json.has("deleteReason")).isFalse();
        assertThat(json.get("deleteReasonLabel").asText()).isEqualTo("Left firm");
    }
}
