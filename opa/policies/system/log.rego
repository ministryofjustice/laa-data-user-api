package system.log

import future.keywords.if

# Decision log masking (https://www.openpolicyagent.org/docs/latest/management-decision-logs/#masking-sensitive-data).
# OPA queries `data.system.log.mask` for every decision before it is written to the console or a
# remote decision log service, and applies the returned JSON Patch-style operations to the logged
# event. `input` here is the full decision log event (not the original policy input), so the
# original request body is reached via `input.input`.
#
# The only values redacted today are the caller's and target user's Entra object identifiers
# (`entra_oid`), sent by the lifecycle policy (`opa/policies/authz/lifecycle.rego`). They are
# stable identifiers for a real person's Entra ID account, so they are replaced rather than
# shipped in cleartext decision logs; the redaction marker is kept (not removed) so a log reader
# can see that masking occurred. Other policies in this bundle do not send `entra_oid`, so this
# mask is a no-op for them.

mask contains {"op": "upsert", "path": "/input/actor/entra_oid", "value": "**REDACTED**"} if {
    input.input.actor.entra_oid
}

mask contains {"op": "upsert", "path": "/input/target/entra_oid", "value": "**REDACTED**"} if {
    input.input.target.entra_oid
}
