package authz

import future.keywords.if
import future.keywords.in

lifecycle_input := {
	"action": "reactivate",
	"actor": {
		"entra_oid": "actor-id",
		"user_type": "INTERNAL",
		"firm_id": null,
		"silas_role_identifiers": ["External User Admin"],
		"permissions": ["ENABLE_EXTERNAL_USER"],
	},
	"target": {
		"entra_oid": "target-id",
		"user_type": "EXTERNAL",
		"firm_id": "firm-a",
		"multi_firm": false,
		"active": false,
		"deactivation_type": "FIRM",
	},
}

test_lifecycle_decision_contains_reason if {
	decision == {"allow": true, "reason": "ALLOWED"} with input as lifecycle_input
	decision == {"allow": false, "reason": "TARGET_USER_NOT_EXTERNAL"} with input as
		object.union(lifecycle_input, {"target": object.union(lifecycle_input.target, {"user_type": "INTERNAL", "active": true})})
	decision == {"allow": false, "reason": "TARGET_USER_NOT_DEACTIVATED"} with input as
		object.union(lifecycle_input, {"target": object.union(lifecycle_input.target, {"active": true})})
	decision == {"allow": false, "reason": "REACTIVATION_NOT_ALLOWED_FOR_DEACTIVATION_TYPE"} with input as
		object.union(lifecycle_input, {"target": object.union(lifecycle_input.target, {"deactivation_type": "PRIVILEGED"})})
	decision == {"allow": false, "reason": "ACTOR_MISSING_LIFECYCLE_PERMISSION"} with input as
		object.union(lifecycle_input, {"actor": object.union(lifecycle_input.actor, {"permissions": []})})
	decision == {"allow": false, "reason": "SELF_TARGET_NOT_ALLOWED"} with input as
		object.union(lifecycle_input, {"target": object.union(lifecycle_input.target, {"entra_oid": "actor-id"})})
	decision == {"allow": false, "reason": "LIFECYCLE_IDENTITY_MISSING"} with input as
		object.union(lifecycle_input, {"target": object.union(lifecycle_input.target, {"entra_oid": null})})
	decision == {"allow": false, "reason": "LIFECYCLE_FIRM_SCOPE_DENIED"} with input as
		object.union(lifecycle_input, {"actor": object.union(lifecycle_input.actor, {"user_type": "EXTERNAL", "firm_id": "firm-b"})})
	decision == {"allow": false, "reason": "INVALID_LIFECYCLE_ACTION"} with input as
		object.union(lifecycle_input, {"action": "unknown"})
	decision == {"allow": true, "reason": "ALLOWED"} with input as
		object.union(lifecycle_input, {"action": "deactivate", "actor": object.union(lifecycle_input.actor,
			{"permissions": ["DISABLE_EXTERNAL_USER"]})})
	decision == {"allow": false, "reason": "ACTOR_MISSING_LIFECYCLE_PERMISSION"} with input as
		object.union(lifecycle_input, {"action": "deactivate"})
}

test_same_firm_external_manager_can_deactivate if {
	allow with input as {
		"action": "deactivate",
		"actor": {
			"entra_oid": "actor-id",
			"user_type": "EXTERNAL",
			"firm_id": "firm-a",
			"silas_role_identifiers": ["External User Manager"],
			"permissions": ["DISABLE_EXTERNAL_USER"],
		},
		"target": {
			"entra_oid": "target-id",
			"user_type": "EXTERNAL",
			"firm_id": "firm-a",
			"multi_firm": false,
			"active": true,
			"deactivation_type": null,
		},
	}
}

test_external_actor_cannot_deactivate_across_firms if {
	not allow with input as {
		"action": "deactivate",
		"actor": {
			"entra_oid": "actor-id",
			"user_type": "EXTERNAL",
			"firm_id": "firm-a",
			"silas_role_identifiers": ["External User Manager"],
			"permissions": ["DISABLE_EXTERNAL_USER"],
		},
		"target": {
			"entra_oid": "target-id",
			"user_type": "EXTERNAL",
			"firm_id": "firm-b",
			"multi_firm": false,
			"active": true,
			"deactivation_type": null,
		},
	}
}

test_actor_cannot_deactivate_self if {
	not allow with input as {
		"action": "deactivate",
		"actor": {
			"entra_oid": "ACTOR-ID",
			"user_type": "INTERNAL",
			"firm_id": null,
			"silas_role_identifiers": ["Global Admin"],
			"permissions": ["DISABLE_EXTERNAL_USER"],
		},
		"target": {
			"entra_oid": "actor-id",
			"user_type": "EXTERNAL",
			"firm_id": "firm-a",
			"multi_firm": false,
			"active": true,
			"deactivation_type": null,
		},
	}
}

test_deactivation_requires_permission if {
	not allow with input as {
		"action": "deactivate",
		"actor": {
			"entra_oid": "actor-id",
			"user_type": "INTERNAL",
			"firm_id": null,
			"silas_role_identifiers": ["Global Admin"],
			"permissions": [],
		},
		"target": {
			"entra_oid": "target-id",
			"user_type": "EXTERNAL",
			"firm_id": "firm-a",
			"multi_firm": false,
			"active": true,
			"deactivation_type": null,
		},
	}
}

test_internal_actor_can_reactivate_firm_deactivation if {
	allow with input as {
		"action": "reactivate",
		"actor": {
			"entra_oid": "actor-id",
			"user_type": "INTERNAL",
			"firm_id": null,
			"silas_role_identifiers": ["External User Admin"],
			"permissions": ["ENABLE_EXTERNAL_USER"],
		},
		"target": {
			"entra_oid": "target-id",
			"user_type": "EXTERNAL",
			"firm_id": "firm-a",
			"multi_firm": false,
			"active": false,
			"deactivation_type": "FIRM",
		},
	}
}

test_firm_manager_cannot_reactivate_privileged_deactivation if {
	not allow with input as {
		"action": "reactivate",
		"actor": {
			"entra_oid": "actor-id",
			"user_type": "EXTERNAL",
			"firm_id": "firm-a",
			"silas_role_identifiers": ["Firm User Manager"],
			"permissions": ["ENABLE_EXTERNAL_USER"],
		},
		"target": {
			"entra_oid": "target-id",
			"user_type": "EXTERNAL",
			"firm_id": "firm-a",
			"multi_firm": false,
			"active": false,
			"deactivation_type": "PRIVILEGED",
		},
	}
}

test_firm_manager_can_reactivate_firm_deactivation_in_same_firm if {
	allow with input as {
		"action": "reactivate",
		"actor": {
			"entra_oid": "actor-id",
			"user_type": "EXTERNAL",
			"firm_id": "firm-a",
			"silas_role_identifiers": ["Firm User Manager"],
			"permissions": ["ENABLE_EXTERNAL_USER"],
		},
		"target": {
			"entra_oid": "target-id",
			"user_type": "EXTERNAL",
			"firm_id": "firm-a",
			"multi_firm": false,
			"active": false,
			"deactivation_type": "FIRM",
		},
	}
}

test_firm_manager_cannot_reactivate_sync_deactivation if {
	not allow with input as {
		"action": "reactivate",
		"actor": {
			"entra_oid": "actor-id",
			"user_type": "EXTERNAL",
			"firm_id": "firm-a",
			"silas_role_identifiers": ["Firm User Manager"],
			"permissions": ["ENABLE_EXTERNAL_USER"],
		},
		"target": {
			"entra_oid": "target-id",
			"user_type": "EXTERNAL",
			"firm_id": "firm-a",
			"multi_firm": false,
			"active": false,
			"deactivation_type": "SYNC",
		},
	}
}

test_legacy_deactivation_requires_internal_management_role if {
	not allow with input as {
		"action": "reactivate",
		"actor": {
			"entra_oid": "actor-id",
			"user_type": "INTERNAL",
			"firm_id": null,
			"silas_role_identifiers": ["Firm User Manager"],
			"permissions": ["ENABLE_EXTERNAL_USER"],
		},
		"target": {
			"entra_oid": "target-id",
			"user_type": "EXTERNAL",
			"firm_id": "firm-a",
			"multi_firm": false,
			"active": false,
			"deactivation_type": null,
		},
	}
}

test_reactivation_denied_when_target_is_active if {
	not allow with input as {
		"action": "reactivate",
		"actor": {
			"entra_oid": "actor-id",
			"user_type": "INTERNAL",
			"firm_id": null,
			"silas_role_identifiers": ["Global Admin"],
			"permissions": ["ENABLE_EXTERNAL_USER"],
		},
		"target": {
			"entra_oid": "target-id",
			"user_type": "EXTERNAL",
			"firm_id": "firm-a",
			"multi_firm": false,
			"active": true,
			"deactivation_type": "NONE",
		},
	}
}
