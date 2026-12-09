package authz.set_active_profile

import future.keywords.if

test_external_actor_can_select_own_visible_external_profile if {
	allow with input as {
		"actor": {"user_type": "EXTERNAL", "active_external_profile": true, "multi_firm_user": true},
		"target": {
			"exists": true,
			"owned_by_actor": true,
			"visible_to_actor": true,
			"user_type": "EXTERNAL",
		},
	}
}

test_denied_when_actor_has_no_active_external_profile if {
	not allow with input as {
		"actor": {"user_type": "EXTERNAL", "active_external_profile": false, "multi_firm_user": true},
		"target": {
			"exists": true,
			"owned_by_actor": true,
			"visible_to_actor": true,
			"user_type": "EXTERNAL",
		},
	}
}

test_denied_when_actor_is_not_a_multi_firm_user if {
	not allow with input as {
		"actor": {"user_type": "EXTERNAL", "active_external_profile": true, "multi_firm_user": false},
		"target": {
			"exists": true,
			"owned_by_actor": true,
			"visible_to_actor": true,
			"user_type": "EXTERNAL",
		},
	}
}

test_denied_for_internal_actor if {
	not allow with input as {
		"actor": {"user_type": "INTERNAL", "active_external_profile": false, "multi_firm_user": true},
		"target": {
			"exists": true,
			"owned_by_actor": true,
			"visible_to_actor": true,
			"user_type": "EXTERNAL",
		},
	}
}

test_denied_when_profile_does_not_exist if {
	not allow with input as {
		"actor": {"user_type": "EXTERNAL", "active_external_profile": true, "multi_firm_user": true},
		"target": {
			"exists": false,
			"owned_by_actor": false,
			"visible_to_actor": false,
			"user_type": null,
		},
	}
}

test_denied_when_profile_is_not_owned_by_actor if {
	not allow with input as {
		"actor": {"user_type": "EXTERNAL", "active_external_profile": true, "multi_firm_user": true},
		"target": {
			"exists": true,
			"owned_by_actor": false,
			"visible_to_actor": true,
			"user_type": "EXTERNAL",
		},
	}
}

test_denied_when_profile_is_not_visible_to_actor if {
	not allow with input as {
		"actor": {"user_type": "EXTERNAL", "active_external_profile": true, "multi_firm_user": true},
		"target": {
			"exists": true,
			"owned_by_actor": true,
			"visible_to_actor": false,
			"user_type": "EXTERNAL",
		},
	}
}

test_denied_for_internal_target_profile if {
	not allow with input as {
		"actor": {"user_type": "EXTERNAL", "active_external_profile": true, "multi_firm_user": true},
		"target": {
			"exists": true,
			"owned_by_actor": true,
			"visible_to_actor": true,
			"user_type": "INTERNAL",
		},
	}
}
