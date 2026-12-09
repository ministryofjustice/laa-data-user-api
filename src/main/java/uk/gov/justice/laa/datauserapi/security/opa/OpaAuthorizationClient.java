package uk.gov.justice.laa.datauserapi.security.opa;

import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import tools.jackson.databind.JsonNode;
import uk.gov.justice.laa.datauserapi.exception.OpaUnavailableException;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.TreeSet;
import java.util.Set;
import java.util.UUID;
import java.util.HashSet;
import uk.gov.justice.laa.datauserapi.contracts.domain.UserType;
import uk.gov.justice.laa.datauserapi.contracts.response.CurrentUserPermissionsResponse;
import uk.gov.justice.laa.datauserapi.security.opa.trial.ProfileTrialInput;
import uk.gov.justice.laa.datauserapi.security.opa.trial.ProfileTrialDecision;
import uk.gov.justice.laa.datauserapi.security.opa.setactiveprofile.SetActiveProfileOpaInput;
import uk.gov.justice.laa.datauserapi.security.opa.usersearch.UcastNode;
import uk.gov.justice.laa.datauserapi.security.opa.usersearch.UserSearchVisibilityActor;
import uk.gov.justice.laa.datauserapi.security.opa.usersearch.UserSearchVisibilityFilter;

@Component
public class OpaAuthorizationClient {

    private final RestClient restClient;

    public OpaAuthorizationClient(RestClient opaRestClient) {
        this.restClient = opaRestClient;
    }

    public OpaLifecycleDecision lifecycleDecision(OpaAuthorizationInput input) {
        JsonNode response;
        try {
            response = restClient.post()
                    .uri("/v1/data/authz/decision")
                    .body(toRequest(input))
                    .retrieve()
                    .body(JsonNode.class);
        } catch (RestClientException exception) {
            throw new OpaUnavailableException("OPA authorization request failed", exception);
        }

        JsonNode result = response == null ? null : response.get("result");
        if (result == null || !result.isObject() || !result.path("allow").isBoolean()
                || !result.path("reason").isString()) {
            throw new OpaUnavailableException("OPA lifecycle response contained an invalid decision");
        }
        OpaLifecycleDecision.Reason reason;
        try {
            reason = OpaLifecycleDecision.Reason.valueOf(result.get("reason").stringValue());
        } catch (IllegalArgumentException exception) {
            throw new OpaUnavailableException("OPA lifecycle response contained an unsupported reason", exception);
        }
        boolean allow = result.get("allow").booleanValue();
        if (allow != (reason == OpaLifecycleDecision.Reason.ALLOWED)) {
            throw new OpaUnavailableException("OPA lifecycle response contained an inconsistent decision");
        }
        return new OpaLifecycleDecision(allow, reason);
    }

    public Optional<List<String>> callerPermissions(List<String> roles) {
        JsonNode response;
        try {
            response = restClient.post()
                    .uri("/v1/data/authz/permissions/caller_permissions")
                    .body(Map.of("input", Map.of("roles", roles)))
                    .retrieve()
                    .body(JsonNode.class);
        } catch (RestClientException exception) {
            throw new OpaUnavailableException("OPA caller permissions request failed", exception);
        }

        JsonNode result = response == null ? null : response.get("result");
        if (result == null || !result.isObject()
                || !result.has("allow") || !result.get("allow").isBoolean()
                || !result.has("permissions") || !result.get("permissions").isArray()) {
            throw new OpaUnavailableException("OPA caller permissions response contained an invalid decision");
        }
        TreeSet<String> permissions = new TreeSet<>();
        for (JsonNode permission : result.get("permissions")) {
            if (!permission.isString() || !permission.stringValue().matches("[A-Z][A-Z0-9_]*")) {
                throw new OpaUnavailableException("OPA caller permissions response contained an invalid permission");
            }
            permissions.add(permission.stringValue());
            if (permissions.size() > CurrentUserPermissionsResponse.MAX_PERMISSIONS) {
                throw new OpaUnavailableException("OPA caller permissions response exceeded the permission limit");
            }
        }
        boolean allowed = result.get("allow").booleanValue();
        if (allowed == permissions.isEmpty()) {
            throw new OpaUnavailableException("OPA caller permissions response contained an inconsistent decision");
        }
        return allowed ? Optional.of(List.copyOf(permissions)) : Optional.empty();
    }

    public boolean setActiveProfileAllowed(SetActiveProfileOpaInput input) {
        JsonNode response;
        try {
            response = restClient.post()
                    .uri("/v1/data/authz/set_active_profile/allow")
                    .body(Map.of("input", toRequest(input)))
                    .retrieve()
                    .body(JsonNode.class);
        } catch (RestClientException exception) {
            throw new OpaUnavailableException("OPA set active profile request failed", exception);
        }

        JsonNode result = response == null ? null : response.get("result");
        if (result == null || !result.isBoolean()) {
            throw new OpaUnavailableException("OPA set active profile response did not contain a boolean decision");
        }
        return result.booleanValue();
    }

    public ProfileTrialDecision profileDecision(ProfileTrialInput input) {
        JsonNode response;
        try {
            response = restClient.post().uri("/v1/data/authz/trial")
                    .body(Map.of("input", input)).retrieve().body(JsonNode.class);
        } catch (RestClientException exception) {
            throw new OpaUnavailableException("OPA profile trial request failed", exception);
        }
        JsonNode result = response == null ? null : response.get("result");
        if (result == null || !result.isObject() || !result.path("allow").isBoolean()
                || !result.path("reason").isString() || !result.path("queryFilters").isObject()) {
            throw new OpaUnavailableException("OPA profile trial response contained an invalid decision");
        }
        JsonNode filters = result.get("queryFilters");
        if (filters.size() != 3 || !filters.has("firmId") || !(filters.get("firmId").isNull() || filters.get("firmId").isString())
                || !filters.path("userTypes").isArray() || !filters.path("roleIds").isArray()) {
            throw new OpaUnavailableException("OPA profile trial response contained invalid filters");
        }
        Set<UserType> types = new HashSet<>();
        Set<UUID> roles = new HashSet<>();
        UUID firm;
        ProfileTrialDecision.Reason reason;
        try {
            reason = ProfileTrialDecision.Reason.valueOf(result.get("reason").stringValue());
            firm = filters.get("firmId").isNull() ? null : canonicalUuid(filters.get("firmId").stringValue());
            for (JsonNode type : filters.get("userTypes")) {
                if (!type.isString()) {
                    throw new IllegalArgumentException("Invalid user type");
                }
                types.add(UserType.valueOf(type.stringValue()));
            }
            for (JsonNode role : filters.get("roleIds")) {
                if (!role.isString()) {
                    throw new IllegalArgumentException("Invalid role ID");
                }
                roles.add(canonicalUuid(role.stringValue()));
            }
        } catch (IllegalArgumentException exception) {
            throw new OpaUnavailableException("OPA profile trial response contained unsupported filter values", exception);
        }
        boolean allow = result.get("allow").booleanValue();
        if (allow != (reason == ProfileTrialDecision.Reason.ALLOWED)
                || !input.roles().keySet().containsAll(roles)
                || (!allow && (firm != null || !types.isEmpty() || !roles.isEmpty()))
                || (allow && types.isEmpty())
                || (allow && input.target() != null && !types.contains(input.target().userType()))
                || (allow && input.target() != null && firm != null && !firm.equals(input.target().firmId()))
                || (!roles.isEmpty() && input.operation() != uk.gov.justice.laa.datauserapi.security.opa.trial.ProfileTrialOperation.ASSIGNABLE)
                || (input.actor().userType() == UserType.EXTERNAL && allow
                && (firm == null || !firm.equals(input.actor().firmId()) || types.contains(UserType.INTERNAL)))) {
            throw new OpaUnavailableException("OPA profile trial response contained inconsistent constraints");
        }
        return new ProfileTrialDecision(allow, reason, new ProfileTrialDecision.Filters(firm, types, roles));
    }

    /**
     * Asks OPA which {@code EntraUser} rows the actor may see on the user search query, via the
     * {@code POST /v1/compile/filters/user_search_include} Compile API. The response is one of:
     * no {@code result} key at all (unconditional deny), {@code result.query} an empty object
     * (unconditional allow), or {@code result.query} a UCAST node the caller must translate into
     * a row filter.
     */
    public UserSearchVisibilityFilter userSearchVisibilityFilter(UserSearchVisibilityActor actor) {
        JsonNode response;
        try {
            response = restClient.post()
                    .uri("/v1/compile/filters/user_search_include")
                    .header("Accept", "application/vnd.opa.ucast.all+json")
                    .body(Map.of("input", Map.of("actor", toRequest(actor))))
                    .retrieve()
                    .body(JsonNode.class);
        } catch (RestClientException exception) {
            throw new OpaUnavailableException("OPA user search filter request failed", exception);
        }

        if (response == null || !response.has("result")) {
            return new UserSearchVisibilityFilter.DenyAll();
        }
        JsonNode result = response.get("result");
        if (!result.isObject() || !result.path("query").isObject()) {
            throw new OpaUnavailableException("OPA user search filter response contained an invalid decision");
        }
        JsonNode query = result.get("query");
        if (query.isEmpty()) {
            return new UserSearchVisibilityFilter.AllowAll();
        }
        return new UserSearchVisibilityFilter.Conditional(toUcastNode(query));
    }

    private static UcastNode toUcastNode(JsonNode node) {
        if (!node.isObject() || !node.path("type").isString()) {
            throw new OpaUnavailableException("OPA user search filter response contained an invalid UCAST node");
        }
        String type = node.get("type").stringValue();
        return switch (type) {
            case "compound" -> toUcastCompound(node);
            case "field" -> toUcastField(node);
            default -> throw new OpaUnavailableException("OPA user search filter response contained an unsupported UCAST node type");
        };
    }

    private static UcastNode.Compound toUcastCompound(JsonNode node) {
        if (!node.path("operator").isString() || !node.path("value").isArray()) {
            throw new OpaUnavailableException("OPA user search filter response contained an invalid UCAST compound node");
        }
        List<UcastNode> children = new ArrayList<>();
        for (JsonNode child : node.get("value")) {
            children.add(toUcastNode(child));
        }
        return new UcastNode.Compound(node.get("operator").stringValue(), List.copyOf(children));
    }

    private static UcastNode.Field toUcastField(JsonNode node) {
        if (!node.path("field").isString() || !node.path("operator").isString() || !node.has("value")) {
            throw new OpaUnavailableException("OPA user search filter response contained an invalid UCAST field node");
        }
        return new UcastNode.Field(node.get("field").stringValue(), node.get("operator").stringValue(), toJavaValue(node.get("value")));
    }

    private static Object toJavaValue(JsonNode node) {
        if (node.isNull()) {
            return null;
        }
        if (node.isBoolean()) {
            return node.booleanValue();
        }
        if (node.isString()) {
            return node.stringValue();
        }
        if (node.isNumber()) {
            return node.numberValue();
        }
        if (node.isArray()) {
            List<Object> values = new ArrayList<>();
            for (JsonNode element : node) {
                values.add(toJavaValue(element));
            }
            return List.copyOf(values);
        }
        throw new OpaUnavailableException("OPA user search filter response contained an unsupported value type");
    }

    private static UUID canonicalUuid(String value) {
        UUID id = UUID.fromString(value);
        if (!id.toString().equals(value)) {
            throw new IllegalArgumentException("Non-canonical UUID");
        }
        return id;
    }

    private static Map<String, Object> toRequest(OpaAuthorizationInput input) {
        Map<String, Object> actor = new LinkedHashMap<>();
        actor.put("entra_oid", input.actor().entraOid());
        actor.put("user_type", input.actor().userType());
        actor.put("firm_id", input.actor().firmId());
        actor.put("silas_role_identifiers", input.actor().silasRoleIdentifiers());
        actor.put("permissions", input.actor().permissions());

        Map<String, Object> target = new LinkedHashMap<>();
        target.put("entra_oid", input.target().entraOid());
        target.put("user_type", input.target().userType());
        target.put("firm_id", input.target().firmId());
        target.put("multi_firm", input.target().multiFirm());
        target.put("active", input.target().active());
        target.put("deactivation_type", input.target().deactivationType());

        return Map.of("input", Map.of(
                "action", input.action(),
                "actor", actor,
                "target", target));
    }

    private static Map<String, Object> toRequest(SetActiveProfileOpaInput input) {
        Map<String, Object> target = new LinkedHashMap<>();
        target.put("exists", input.target().exists());
        target.put("owned_by_actor", input.target().ownedByActor());
        target.put("visible_to_actor", input.target().visibleToActor());
        target.put("user_type", input.target().userType());

        Map<String, Object> actor = Map.of(
                "user_type", input.actor().userType(),
                "active_external_profile", input.actor().activeExternalProfile(),
                "multi_firm_user", input.actor().multiFirmUser());

        return Map.of("actor", actor, "target", target);
    }

    private static Map<String, Object> toRequest(UserSearchVisibilityActor actor) {
        Map<String, Object> request = new LinkedHashMap<>();
        request.put("actor_internal", actor.actorInternal());
        request.put("actor_external", actor.actorExternal());
        request.put("can_view_internal_users", actor.canViewInternalUsers());
        request.put("can_view_external_users", actor.canViewExternalUsers());
        request.put("firm_id", actor.firmId());
        return request;
    }

}
