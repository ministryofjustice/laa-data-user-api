package uk.gov.justice.laa.datauserapi.security.opa.usersearch;

import java.util.ArrayList;
import java.util.List;

import org.springframework.stereotype.Component;

/**
 * Java equivalent of {@code filters.user_search_include} for deployments without OPA.
 */
@Component
public class UserSearchJavaVisibilityPolicy {

    public UserSearchVisibilityFilter resolve(UserSearchVisibilityActor actor) {
        List<UcastNode> visibleRows = new ArrayList<>();

        if (actor.actorInternal() && actor.canViewInternalUsers()) {
            visibleRows.add(field("row.user_type", "INTERNAL"));
        }
        if (actor.actorInternal() && actor.canViewExternalUsers()) {
            visibleRows.add(field("row.user_type", "EXTERNAL"));
        }
        if (actor.actorExternal() && actor.canViewExternalUsers() && actor.firmId() != null) {
            UcastNode userType = field("row.user_type", "EXTERNAL");
            UcastNode firm = field("row.firm_id", actor.firmId().toString());
            UcastNode singleFirm = and(userType, firm, new UcastNode.Field("row.multi_firm_user", "eq", false));
            UcastNode multiFirm = and(userType, firm,
                    new UcastNode.Field("row.multi_firm_user", "eq", true),
                    new UcastNode.Field("row.active_profile", "eq", true));
            visibleRows.add(new UcastNode.Compound("or", List.of(singleFirm, multiFirm)));
        }

        if (visibleRows.isEmpty()) {
            return new UserSearchVisibilityFilter.DenyAll();
        }
        UcastNode visibility = visibleRows.size() == 1
                ? visibleRows.getFirst()
                : new UcastNode.Compound("or", List.copyOf(visibleRows));
        return new UserSearchVisibilityFilter.Conditional(visibility);
    }

    private static UcastNode.Field field(String name, String value) {
        return new UcastNode.Field(name, "eq", value);
    }

    private static UcastNode.Compound and(UcastNode... nodes) {
        return new UcastNode.Compound("and", List.of(nodes));
    }
}
