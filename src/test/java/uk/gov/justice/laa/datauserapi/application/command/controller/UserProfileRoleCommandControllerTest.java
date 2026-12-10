package uk.gov.justice.laa.datauserapi.application.command.controller;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.authentication;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import uk.gov.justice.laa.datauserapi.application.command.handler.AssignAppRolesHandler;
import uk.gov.justice.laa.datauserapi.application.command.handler.RemoveAppRolesHandler;
import uk.gov.justice.laa.datauserapi.application.command.handler.UpdateAppRolesHandler;
import uk.gov.justice.laa.datauserapi.authorisation.JwtToAuthenticatedEntraUserConverter;
import uk.gov.justice.laa.datauserapi.config.JacksonConfig;
import uk.gov.justice.laa.datauserapi.config.SecurityConfig;
import uk.gov.justice.laa.datauserapi.dto.AuthenticatedEntraUser;
import uk.gov.justice.laa.datauserapi.exception.GlobalExceptionHandler;
import uk.gov.justice.laa.datauserapi.exception.RoleManagementValidationException;
import uk.gov.justice.laa.datauserapi.exception.UserProfileNotFoundException;

@WebMvcTest(UserProfileRoleCommandController.class)
@Import({JacksonConfig.class, SecurityConfig.class, GlobalExceptionHandler.class})
@ActiveProfiles("test")
class UserProfileRoleCommandControllerTest {
    private static final String BASE = "/api/v1/commands/user-profiles/";
    private static final UUID PROFILE_ID = UUID.randomUUID();
    private static final UUID ROLE_ID = UUID.randomUUID();
    @Autowired private MockMvc mockMvc;
    @MockitoBean private AssignAppRolesHandler assignHandler;
    @MockitoBean private RemoveAppRolesHandler removeHandler;
    @MockitoBean private UpdateAppRolesHandler updateHandler;
    @MockitoBean private JwtToAuthenticatedEntraUserConverter converter;
    @MockitoBean private JwtDecoder jwtDecoder;

    @Test
    void semanticRoleValidationReturns422() throws Exception {
        doThrow(new RoleManagementValidationException()).when(assignHandler).handle(any(), any());
        mockMvc.perform(post(BASE + "assign-app-roles").with(authentication(admin()))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"userProfileId":"%s","appRoleIds":["%s"]}
                                """.formatted(PROFILE_ID, ROLE_ID)))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.status").value(422));
    }

    @ParameterizedTest
    @ValueSource(strings = {"assign-app-roles", "remove-app-roles", "update-app-roles"})
    void missingAndInaccessibleProfilesReturnTheSameGeneric403(String endpoint) throws Exception {
        UserProfileNotFoundException missing = new UserProfileNotFoundException(PROFILE_ID);
        AccessDeniedException inaccessible = new AccessDeniedException("Profile is inaccessible");
        String content = switch (endpoint) {
            case "assign-app-roles" -> {
                doThrow(missing, inaccessible).when(assignHandler).handle(any(), any());
                yield """
                        {"userProfileId":"%s","appRoleIds":[]}
                        """.formatted(PROFILE_ID);
            }
            case "remove-app-roles" -> {
                doThrow(missing, inaccessible).when(removeHandler).handle(any(), any());
                yield """
                        {"userProfileId":"%s","appRoleIds":[]}
                        """.formatted(PROFILE_ID);
            }
            case "update-app-roles" -> {
                doThrow(missing, inaccessible).when(updateHandler).handle(any(), any());
                yield """
                        {"userProfileId":"%s","appsAndRoles":[]}
                        """.formatted(PROFILE_ID);
            }
            default -> throw new IllegalArgumentException("Unexpected endpoint");
        };
        MvcResult missingResponse = mockMvc.perform(post(BASE + endpoint).with(authentication(admin()))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(content))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.status").value(403))
                .andReturn();
        MvcResult inaccessibleResponse = mockMvc.perform(post(BASE + endpoint).with(authentication(admin()))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(content))
                .andExpect(status().isForbidden())
                .andReturn();

        assertThat(missingResponse.getResponse().getContentType()).startsWith("application/problem+json");
        assertThat(missingResponse.getResponse().getContentAsString())
                .isEqualTo(inaccessibleResponse.getResponse().getContentAsString())
                .doesNotContain(PROFILE_ID.toString());
    }

    @Test
    void duplicateSelectionsReturn400() throws Exception {
        mockMvc.perform(post(BASE + "assign-app-roles").with(authentication(admin()))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"userProfileId":"%s","appRoleIds":["%s","%s"]}
                                """.formatted(PROFILE_ID, ROLE_ID, ROLE_ID)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.status").value(400));
        verifyNoInteractions(assignHandler);
    }

    @Test
    void malformedRequestReturns400() throws Exception {
        mockMvc.perform(post(BASE + "update-app-roles").with(authentication(admin()))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"userProfileId":"%s","appsAndRoles":[{}]}
                                """.formatted(PROFILE_ID)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.status").value(400));
        verifyNoInteractions(updateHandler);
    }

    private UsernamePasswordAuthenticationToken admin() {
        return new UsernamePasswordAuthenticationToken(AuthenticatedEntraUser.builder().build(), null,
                List.of(new SimpleGrantedAuthority("SCOPE_user_data.admin")));
    }
}
