package uk.gov.justice.laa.datauserapi.security.opa.setactiveprofile;

/** Attribute facts submitted to OPA to authorise selecting a user's active profile. */
public record SetActiveProfileOpaInput(Actor actor, Target target) {

    public record Actor(String userType, boolean activeExternalProfile, boolean multiFirmUser) {
    }

    public record Target(boolean exists, boolean ownedByActor, boolean visibleToActor, String userType) {
    }
}
