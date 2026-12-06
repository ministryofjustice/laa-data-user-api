package authz.set_active_profile

import future.keywords.if

default allow := false

# ABAC rules for selecting a user's active profile. The actor must currently hold an active,
# external profile, and the requested profile must exist, belong to the actor, be one of the
# actor's own linked (visible) profiles, and itself be an external profile.
allow if {
	input.actor.user_type == "EXTERNAL"
	input.actor.active_external_profile == true
	input.target.exists == true
	input.target.owned_by_actor == true
	input.target.visible_to_actor == true
	input.target.user_type == "EXTERNAL"
}
