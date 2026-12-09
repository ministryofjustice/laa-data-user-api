package system.log

import future.keywords.if

# Decision log masking (https://www.openpolicyagent.org/docs/latest/management-decision-logs/#masking-sensitive-data).
# OPA queries `data.system.log.mask` for every decision before it is written to the console or a
# remote decision log service, and applies the returned JSON Patch-style operations to the logged
# event. `input` here is the full decision log event (not the original policy input), so the
# original request body is reached via `input.input`.
#
# The only values redacted today are the caller's and target user's Entra object identifiers.
# They are stable identifiers for a real person's Entra ID account, so they are replaced rather
# than shipped in cleartext decision logs; the redaction marker is kept (not removed) so a log
# reader can see that masking occurred. Other policies in this bundle do not send either field, so
# a given mask rule is a no-op for them.
#
# Two wire conventions exist in this bundle: the lifecycle policy
# (`opa/policies/authz/lifecycle.rego`) sends snake_case `entra_oid`, while the profile trial
# policy (`opa/policies/authz/profile_trial.rego`) sends camelCase `entraOid` (matching the rest of
# its input, which mirrors Java record field names). Both are masked so the trial actor's Entra OID
# is not written unredacted into the decision log.

mask contains {"op": "upsert", "path": "/input/actor/entra_oid", "value": "**REDACTED**"} if {
    input.input.actor.entra_oid
}

mask contains {"op": "upsert", "path": "/input/target/entra_oid", "value": "**REDACTED**"} if {
    input.input.target.entra_oid
}

mask contains {"op": "upsert", "path": "/input/actor/entraOid", "value": "**REDACTED**"} if {
    input.input.actor.entraOid
}

mask contains {"op": "upsert", "path": "/input/target/entraOid", "value": "**REDACTED**"} if {
    input.input.target.entraOid
}
