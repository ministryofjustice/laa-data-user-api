package uk.gov.justice.laa.datauserapi.application.command.controller;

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
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import uk.gov.justice.laa.datauserapi.application.command.handler.AssignAppRolesHandler;
import uk.gov.justice.laa.datauserapi.application.command.handler.RemoveAppRolesHandler;
import uk.gov.justice.laa.datauserapi.application.command.handler.UpdateAppRolesHandler;
import uk.gov.justice.laa.datauserapi.authorisation.JwtToAuthenticatedEntraUserConverter;
import uk.gov.justice.laa.datauserapi.config.JacksonConfig;
import uk.gov.justice.laa.datauserapi.config.SecurityConfig;
import uk.gov.justice.laa.datauserapi.dto.AuthenticatedEntraUser;
import uk.gov.justice.laa.datauserapi.exception.GlobalExceptionHandler;
import uk.gov.justice.laa.datauserapi.exception.RoleManagementProfileNotFoundException;
import uk.gov.justice.laa.datauserapi.exception.RoleManagementValidationException;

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

    @Test
    void missingProfileReturns404() throws Exception {
        doThrow(new RoleManagementProfileNotFoundException(PROFILE_ID)).when(removeHandler).handle(any(), any());
        mockMvc.perform(post(BASE + "remove-app-roles").with(authentication(admin()))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"userProfileId":"%s","appRoleIds":[]}
                                """.formatted(PROFILE_ID)))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.status").value(404));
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
