package system.log_test

import data.system.log
import future.keywords.if

test_masks_actor_and_target_entra_oid if {
    event := {"input": {
        "action": "deactivate",
        "actor": {"entra_oid": "actor-oid"},
        "target": {"entra_oid": "target-oid"},
    }}

    log.mask with input as event == {
        {"op": "upsert", "path": "/input/actor/entra_oid", "value": "**REDACTED**"},
        {"op": "upsert", "path": "/input/target/entra_oid", "value": "**REDACTED**"},
    }
}

test_masks_only_the_identifiers_present if {
    event := {"input": {"actor": {"entra_oid": "actor-oid"}}}

    log.mask with input as event == {{"op": "upsert", "path": "/input/actor/entra_oid", "value": "**REDACTED**"}}
}

test_no_mask_when_no_entra_oid_is_present if {
    event := {"input": {"roles": ["Global Admin"]}}

    log.mask with input as event == set()
}

test_masks_camel_case_actor_entra_oid_from_profile_trial if {
    event := {"input": {
        "operation": "SEARCH",
        "actor": {"entraOid": "actor-oid"},
        "target": {"userType": "EXTERNAL"},
    }}

    log.mask with input as event == {
        {"op": "upsert", "path": "/input/actor/entraOid", "value": "**REDACTED**"},
    }
}
