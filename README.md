# LAA Data User API

Fill me in.

---

## Prerequisites

- Java 25
- Docker (optional, for running dependencies or the application container)

### GitHub Packages Authentication
This project relies on the LAA GitHub Package Registry (`maven.pkg.github.com/ministryofjustice/laa-spring-boot-common`). To successfully download dependencies and build the project, you **must** configure your environment with a GitHub Personal Access Token (PAT).

1. Generate a classic PAT with `read:packages` permissions.
2. Export the credentials in your local environment (`~/.zshrc` or `~/.bashrc`):
```bash
export GITHUB_ACTOR="<your-github-username>"
export GITHUB_TOKEN="<your-personal-access-token>"
```

---

## Running Locally

To start the application locally using Gradle, run:

```bash
./gradlew bootRun
```

The application will start on port `8080` by default. You can test the application is running by visiting the health endpoint:
[http://localhost:8080/actuator/health](http://localhost:8080/actuator/health)

## Container image

Build the application JAR before building the container:

```bash
./gradlew bootJar
docker build -t laa-data-user-api:local .
```

The Dockerfile uses the MOJ LAA Java 25 Corretto Alpine base image. It retains the existing Alpine security updates and runs as the service-specific non-root UID/GID `10000:10000`, without recreating the base image's `appuser` or `appgroup`. Kubernetes mounts an ephemeral writable `/tmp` for the read-only-root container.

---

## Testing 

To run the full suite of unit and integration tests:

```bash
./gradlew test
```

The delete-user persistence regression test uses PostgreSQL Testcontainers to verify that deleting a user
removes their profiles and associations while preserving other users and recording the deletion audit.

### CQRS-lite boundaries

Commands and queries share a database but use separate application packages and
repository interfaces. Entity-to-DTO mapping for user-account queries belongs in
`UserAccountQueryMapper`; query services expose DTOs rather than persistence entities.
Shared DTOs remain supported, but their nested fields and accessor results must
also be entity-free.

ArchUnit enforces read-only transactions on query services and handlers and rejects
writable method-level overrides. Query repository methods must use read-operation
names and SELECT queries; write methods, `@Modifying`, stored procedures, and named
queries that cannot be inspected by the rule are prohibited. Regression tests
exercise both allowed and rejected architecture examples.

The user-profile access queries (`GET /api/v1/queries/user-profiles/{userProfileId}/app-roles`, `/apps`
and `/offices`) are read-only and require the `user_data.read` scope. Each query message
(`GetUserProfileAppRolesQuery`, `GetUserProfileAppsQuery`, `GetUserProfileOfficesQuery`) is annotated with
`@PolicyGuarded(policies = CanViewProfilePolicy.class)` and handled by a `QueryHandler`, so RBAC authorises it
before the handler and its read-only transaction run. `UserProfileVisibilityPolicyInputResolver` loads the target
profile's facts with one lookup and the pure `CanViewProfilePolicy` applies the profile visibility rules: an
external actor may always view their own profile, and may view other profiles in their own firm only if they hold
`VIEW_EXTERNAL_USER`; an internal actor with `VIEW_INTERNAL_USER` may view internal profiles, and an internal
actor with `VIEW_EXTERNAL_USER` may view external profiles. `CanViewProfileDetailsPolicy` and
`CanViewProfileListPolicy` (used by the `getActiveProfile` and `getUserProfiles` queries) apply the same rule
through the shared `ProfileVisibilityEvaluator`, so external actors need `VIEW_EXTERNAL_USER` to see same-firm
colleagues everywhere, not just here. Being internal alone is not enough: per the SiLAS roles
matrix, External User Manager and External User Admin are internal roles without `VIEW_INTERNAL_USER`. A missing
profile and a profile the caller cannot view both return the same generic `403` (`application/problem+json`, detail
"You do not possess the required scopes or permissions to perform this operation."); the `title` and `detail`
carry no profile identifier (`instance` echoes the request path, as for every error response). The denial reason
(`TARGET_PROFILE_NOT_FOUND` or `TARGET_PROFILE_NOT_VISIBLE`) appears only in the server-side log. An actor with no
usable active profile (`ACTOR_NO_ACTIVE_PROFILE`) and a token without the read scope still return `403`.
All data is selected by the requested profile ID, not by the owning account. `/app-roles` accepts optional
`app_id` (internal SiLAS app ID) and `appEntraClientId` filters; `/apps` returns distinct enabled applications
derived from the assigned roles; `/offices` returns every office of the profile's firm when the profile has
unrestricted office access, otherwise only its assigned offices belonging to that firm. Results are not
paginated and are capped at 500 roles, 100 applications and 100 offices, ordered deterministically.

`POST /api/v1/commands/users/set-active-profile` requires the `user_data.admin` scope and accepts
`userEntraObjectId` and `userProfileId`. Only an external caller linked to the requested external
profile may switch it. The profile must belong to the requested user; a missing or inaccessible user
or profile, or an ownership mismatch returns the same generic `403`. The operation is idempotent and
subsequent active-profile queries return the selected profile.

The app and role catalogue queries (`GET /api/v1/queries/apps`, `/apps/{appId}`, `/apps/{appId}/roles`,
`/app-roles/{appRoleId}` and `/role-restrictions`) are read-only and require `user_data.read`. Every query message
implements `AppCatalogueQuery` and declares `@RequiresPermission(Permission.VIEW_LAA_APP_METADATA)`, which an ArchUnit
rule enforces. Only active applications and their roles are returned; an unknown or inactive application, or an
unknown role, is a generic `404` and an active application with no matching roles is `200` with `items: []`. `appId`
and `app_id` are the internal SiLAS app ID; `/apps/{appId}/roles` takes `user_type` (`INTERNAL` or `EXTERNAL`, each
also including `BOTH` roles). `/role-restrictions` is paged (`page_number` from 0, `page_size` 1 to 100) and lists
restrictions whose assigning and assignable roles are both in active applications; its `app_id` filter and the app
fields of each item refer to the role being assigned. Lists are capped at 100 applications and 500 roles.

The User Access Audit CSV export (`GET /api/v1/queries/audit/users/export`) is read-only and requires the
stricter `user_data.admin` scope (an ArchUnit exception to the usual `user_data.read` requirement for query
controllers, since it is accepted as a superset of read) plus `EXPORT_AUDIT_DATA`, authorised via
`ExportAuditUsersQuery`'s `@PolicyGuarded(CanExportAuditUsersPolicy.class)`. The request must be constrained,
server-side, to either a single firm (`user_type` not `INTERNAL`, with `firm_id`) or to `INTERNAL` users only
(`user_type=INTERNAL`, no `firm_id`); an unconstrained or conflicting combination of these two fails
`AuditUserExportCriteria` bean validation and returns `400` before authorisation runs. Supported filters are
`user_type`, `user_account_status`, `firm_id`, `office_id`, `app_id`, `app_role_id` and `never_activated_filter`.
`AuditUserExportQueryRepository` resolves matching profile IDs using keyset (cursor) pagination — each batch
requests IDs greater than the last-seen ID from the previous batch, ordered ascending, rather than an offset page
number, so profiles inserted or deleted elsewhere during a long export cannot cause a later batch to skip or
duplicate a profile — then batch-loads full details with roles and app data fetched (office data is never
fetched there; office filtering happens entirely in the ID query). `AuditUserExportBatchReader` clears the JPA
persistence context after mapping each batch to DTOs, so entities loaded by one batch do not stay cached for the
whole export under Open EntityManager in View (left enabled for the rest of the application); a multi-firm user
appears only in the single firm (or `INTERNAL`) context being exported, never across every firm they belong to.
`AuditUserExportMapper` preserves the legacy
User Access Audit CSV contract and column order: `Name`, `Email`, `Firm name`, `Firm ID`, `Multi-firm`,
`Provider Admin`, `App Access`, `SiLAS Account Status`, `Roles Assigned`. `Multi-firm` and `Provider Admin` are
rendered as `Yes`/`No`; `Provider Admin` is `Yes` when the profile holds an authz role of type `PROVIDER_ADMIN`
(currently `FIRM_USER_MANAGER`); `App Access` and `Roles Assigned` list every distinct app name / role name on the
profile (not just those matching the request filters), alphabetically sorted and comma-joined. A request matching
no profiles returns `200` with a header-only CSV. The response is streamed (`text/csv`) with `Content-Disposition`
`user-access-audit_<FirmID>_<yyyy-MM-dd>_<HHmm>Z.csv` for a firm export or
`user-access-audit_INTERNAL_<yyyy-MM-dd>_<HHmm>Z.csv` for an INTERNAL-only export, using the UTC
`auditExportClock` bean (the trailing `Z` marks the timestamp as UTC). Only export start metadata
(actor, scope) is logged; CSV content is never logged.

CSV construction for every export (not just audit) is centralised in `service.csv.CsvExportWriter`, a single
reusable, injectable component wrapping one configured `CsvMapper`. Column order, header text and per-column
formatting come entirely from `@JsonPropertyOrder`/`@JsonProperty` on the row record passed to it; feature code
maps its business data to an annotated row type and never constructs CSV infrastructure itself. It writes
incrementally to the supplied `OutputStream` (no intermediate string, no temporary files) and writes a
header-only CSV when there are no rows. Future CSV exports, including scheduler-driven ones, should depend on
this component rather than duplicating CSV construction.

Query service, handler, and controller results are checked recursively for entity
leakage through collections, wrappers, DTO fields, and projection accessors.
Tech Services calls intentionally precede database updates; this ordering is unchanged.

---

## Access control (RBAC)

Command and query handlers use message-level RBAC. Declare the requirement on the command or
query type, not on an individual handler or controller. The `RequiresPermissionAuthorizationManager`
intercepts `handle` methods on `AuthorizationEntryPoint` implementations whose message parameter
has `@RequiresPermission` or `@PolicyGuarded`;
it runs before the handler, including before a handler's transaction is opened. A denial raises
Spring Security's `AccessDeniedException` and is returned as HTTP 403 by the security/exception
handling layer. For policy denials, the manager returns a `PolicyAuthorizationDenial` result, which Spring
Security carries on the resulting `AuthorizationDeniedException`. `GlobalExceptionHandler` returns the same
generic 403 for missing and inaccessible profiles. Its WARN log includes the lowercase policy outcome as
`exception_reason`, alongside `exception_group=authorization_denied` and the existing enum-valued `reasonCode`.

Missing firms raise `FirmNotFoundException` on both command and query paths and retain the
standard HTTP 404 Problem Detail response.

Configuration failures, invalid actor context, missing scopes, and unexpected system failures
return fixed client-safe error details. Original exception diagnostics remain in server logs;
actor identifiers, profile-state diagnostics, and reference-data codes are not echoed in these responses.

For `@RequiresPermission`, the manager collects the permissions from the app roles on the actor's
active profile. By default, `Match.ANY` means the actor must have at least one listed permission;
`Match.ALL` requires every listed permission. After this coarse permission check, authorization
policies run in this order:

1. Applicable global policies, which enforce cross-cutting rules for supported message types.
2. Policies explicitly listed on the message, which enforce rules specific to that action.

Every applicable policy must allow. Policies return `PolicyDecision.allow()` or
`PolicyDecision.deny(PolicyDenialReason.REASON_CODE)`; denials are logged as structured `INFO`
events containing a stable `reasonCode` and a human-readable `reason`. The reason is
not sent to the caller. Missing actors, missing permissions, null messages when policies are
required, and incompatible declared policy/message types fail closed.

### Existing target capabilities and policies

Commands and queries can implement a target capability to opt into reusable rules:

| Capability           | Target                      | Global policy                                                                                                                                         |
|----------------------|-----------------------------|-------------------------------------------------------------------------------------------------------------------------------------------------------|
| `TargetsUser`        | One user by Entra object ID | `ProviderAdminFirmScopePolicy`: non-internal actors must have a firm; the target must not be multi-firm and must have an active profile in that firm. |
| `TargetsUserProfile` | One profile by profile ID   | `ProviderAdminProfileFirmScopePolicy`: non-internal actors must have a firm matching the target profile's firm.                                       |
| `TargetsFirm`        | One firm by firm code       | `ProviderAdminOwnFirmPolicy`: non-internal actors must have a firm matching the target firm code.                                                     |

These policies are Spring components implementing `GlobalAuthorizationPolicy`. They are discovered
automatically and run for every guarded message implementing the corresponding capability.
Internal actors bypass these provider-firm checks; actors without a confirmed internal profile are
scoped and fail closed if they have no firm.

Other reusable command-side policies in `application.command.policy` are:

| Policy                            | Capability                                              | Rule                                                                                                                    |
|-----------------------------------|---------------------------------------------------------|-------------------------------------------------------------------------------------------------------------------------|
| `NotSelfTargetPolicy`             | `TargetsUser`                                           | The actor cannot target their own Entra account.                                                                        |
| `ExternalTargetOnlyPolicy`        | `TargetsUser`                                           | The target user must not be an internal user.                                                                           |
| `ReactivationHierarchyPolicy`     | `UserDeactivationContext` (resolved from `TargetsUser`) | The target must be deactivated, and the actor's authorization roles must permit reactivation for its deactivation type. |
| `NotSelfProfileTargetPolicy`      | `TargetsUserProfile`                                    | The actor cannot target a profile belonging to their own account.                                                       |
| `ExternalProfileTargetOnlyPolicy` | `TargetsUserProfile`                                    | The target profile must not belong to an internal user.                                                                 |

For example, `DeactivateUserCommand` requires `DISABLE_EXTERNAL_USER`, cannot target the actor,
must target an external user, and is subject to the global
same-firm rule. Office-update commands require `EDIT_USER_OFFICE`, apply the profile self/internal
target policies, and are subject to the global profile firm-scope rule.

Individual deactivation requests may repeat deactivation of an already disabled user. Each successful request
calls Tech Services and creates an audit entry. The target is locked and refreshed before the external call,
and the lock is held through the local update. For an already disabled user, the `entra_user` row is updated
only when the actor's resolved deactivation type is equal to or higher than the stored type:
`null/NONE < SYNC < FIRM < LAA < PRIVILEGED`. Lower privilege leaves the entire row unchanged.
Bulk deactivation is asynchronous: the handler checks permission, firm scope and firm existence, then
returns 202 Accepted while `BulkDeactivateFirmUsersService.deactivateAsync` runs on the
`bulkDeactivationExecutor` pool (a full queue returns 503). Per-user outcomes and a summary are logged only.
Bulk failure logs classify invalid user IDs, missing resources, access denials, downstream failures,
database/transaction failures, validation failures, executor rejections, unsuccessful results, and
unexpected runtime faults using the structured `failureType` field. Known per-user failures do not
stop subsequent users; an unexpected runtime-failure guard preserves best-effort processing.
Aborted asynchronous runs also log a classified failure and the original exception.
Bulk and individual deactivation delegate to the shared transactional `DeactivateUserService` workflow
using a target ID, reason, and actor, not another command. Bulk never invokes another handler
or constructs `DeactivateUserCommand`.
Each successful per-user operation calls Tech Services and creates an audit entry; an already disabled
user's row changes only for an equal or higher deactivation type. Bulk authorization checks
`BULK_DISABLE_FIRM_USERS` and the target firm scope once at the bulk handler. It does not require
`DISABLE_EXTERNAL_USER` or apply individual self-target, internal-target, multi-firm, or active-profile
firm-scope policies. Only users returned by the target firm's membership query are processed.
Individual deactivation retains its own permission and target policies at `DeactivateUserHandler`.
Missing users, missing profiles, access denials, and missing scopes share the same generic 403 response
builder without synthesizing exceptions. Actor-context and profile-lookup exceptions expose typed
reasons in structured server logs; reasons and diagnostic messages are not returned to clients.
Exception metrics are derived from structured logs in Splunk; no exception counters are registered.
Console logs use one JSON event per line in every profile, including `local`, via the Logstash encoder.
MDC fields, structured arguments and stack traces are included automatically.
`CorrelationIdFilter` reuses a single incoming `X-Correlation-ID` containing 1-128 ASCII letters, digits, dots,
underscores or hyphens. Missing, invalid or repeated headers are replaced with a generated UUID. The chosen value
is stored as MDC `correlationId` and returned in `X-Correlation-ID`. IDs are diagnostic metadata, not trusted identity.
The filter runs before security,
so authentication failures share the same request ID, and restores the previous context even when a request fails.
Existing log statements need no correlation-ID arguments. Logs outside a request have no correlation ID.
`MdcTaskDecorator` captures MDC at submission and restores the worker's previous context after completion or failure.
It is configured on the default `taskExecutor`, `bulkDeactivationExecutor`, `silasStatusRefreshExecutor`, and
`ccmsRoleSyncExecutor`, covering both unnamed and named `@Async` methods. Configure the same decorator on any future
application executor.
`CorrelationIdInterceptor` forwards the active MDC ID on Tech Services HTTP requests automatically; no header is
added when no ID is present. It reads MDC for each call, so shared clients do not retain another request's ID.
This provides request correlation across cooperating HTTP services, not distributed tracing. Azure SDK token
requests and SQS messages are not covered by this HTTP interceptor.
`ExceptionLogFields` provides an `exception_reason` token using the lowercase typed reason,
for example `active_profile_not_found`. The supported reason enums are
`UserProfileNotFoundReason`, `InvalidActorContextReason`, `InvalidRequestException.Reason`,
`TechServicesClientException.Reason`, and `CcmsNotificationException.Reason`.
User creation failures use explicit `CreateUserException.Reason` values rather than deriving outcomes from HTTP
status codes. Their handling-boundary logs include `exception_group=user_creation` and `exception_reason`;
client Problem Details use fixed safe messages, never exception diagnostics. Local duplicate users retain the
creation endpoint's JSON 409 response containing existing IDs, after its internal-actor and create-permission checks.
When `TECH_SERVICES_CALLS_ENABLED=false`, user creation returns HTTP 503 without creating a simulated
identity or persisting local account/profile records.
Creation lookups use Spring Data `@Query` DTO projections, limited to one result with active profiles first
and profile ID as a deterministic tie-breaker. The normalised email advisory lock remains a native PostgreSQL
query held within the local persistence transaction.
Provisioning failures are logged only at the HTTP handling boundary. If a local write fails after provisioning,
a separate `event=identity_reconciliation_required` records the retained identity and reconciliation step without
duplicating the exception stack trace. Creation events use structured fields and the request's MDC `correlationId`.
Project exceptions with typed reasons implement `LaaDataApiException<R>` and provide a non-null `reason()`.
Logging reads this contract automatically; adding an exception requires no logging switch updates.
The access-denied handling boundary reads the typed reason of a policy denial through the `TypedDenial` contract
(implemented by `PolicyAuthorizationDenial`, so the exception package does not depend on the security package)
and passes it to the logging helper's generic enum overload for the same `exception_reason` field. The helper
does not inspect security-specific exceptions; ordinary access denials retain their class-derived fallback reason.
An ArchUnit rule rejects project exceptions exposing enum fields or enum-returning methods without
the contract. Constructors reject null explicit reasons, and tests cover factories and legacy defaults.
Exceptions without a typed reason use the same readable value as `exception_group`.
Repeated multi-firm conversion raises `UserAlreadyMultiFirmException`, with group and reason
`user_already_multi_firm`; the client still receives the generic HTTP 409 conflict response.
Each of these log events also includes `exception_group`. Every project exception declares a stable
snake-case value through `ExceptionGroup.groupName()` (for example `user_profile_not_found`,
`invalid_actor_context`, or `tech_services_client`). `LaaDataApiException` extends this contract.
An ArchUnit rule requires every concrete project exception to declare its own group, including subclasses.
Renaming a project exception does not change its group. Only third-party exceptions derive groups
from their class names, removing the `Exception` suffix and converting to snake case.
Tokens never depend on diagnostic messages or identifiers; explicit group values and reason enum
constants form the reporting contract and should not change without updating dependent searches.

HTTP exception handlers and bulk, role-cleanup, and CCMS exception logs include `exception_reason`.
Catch-block logs in the Tech Services token provider, JWT decoders, and refresh-task submission also include
both fields. Library exceptions use their own readable class name when no typed reason is available.
Wrap-and-rethrow catches do not add duplicate logs; the handling boundary records the translated exception.
There is no `failureStage` field. CCMS send attempts and terminal failures share the same token;
exclude the `"CCMS notification attempt failed"` message when counting terminal failures.
A logged exception does not necessarily mean a failed HTTP request: best-effort work may continue successfully.
Counts across all logs represent log events rather than distinct failures: lower-level diagnostics and
handling-boundary logs may describe the same failure. Select the relevant event messages for outcome metrics.
Stack traces and existing diagnostic fields remain in the same log event and client responses are unchanged.
For example, after selecting the application's index/sourcetype in Splunk:

```spl
exception_reason=* NOT message="CCMS notification attempt failed"
| stats count by exception_group exception_reason
```

For profile failures only:

```spl
exception_group=user_profile_not_found
| timechart count by exception_reason
```

Exception handling uses domain-specific exceptions for business and integration failures.
Tech Services transport, response-mapping, and token exceptions retain distinct groups and typed
downstream, invalid-response, and authentication reasons through the shared exception base.
Invalid deactivation reasons and firm sorting use typed request-validation reasons.
Missing users/profiles return generic 403 responses; other missing resources return 404.
Mapping a target user without an active profile raises `UserProfileNotFoundException` with
`ACTIVE_PROFILE_NOT_FOUND`, not an actor-context exception.
Conflict, invalid-identifier, configuration, and unexpected-error responses use fixed client-safe
details, never exception messages. Structured server logs retain reasons, context, and stack traces.
ArchUnit rejects construction of generic `Exception` and `RuntimeException` in application code.
Spring-proxied CCMS notifications retry serialization and AWS SDK failures up to three times and recover to a logged failure;
unexpected programming faults are neither retried nor treated as successful delivery.
Missing CCMS clients or queues return an unsuccessful notification result, never a successful delivery.
Role-cleanup downstream failures remain best-effort during user deletion; unexpected faults propagate.
Empty, blank, or JSON-null successful group-removal responses are classified as `INVALID_RESPONSE`
and remain best-effort during deletion. Regression tests exercise the real Spring async proxy and
configured bulk executor: submissions return 202 while workers are blocked, and a full pool/queue returns 503.
Deliberate last-resort runtime guards remain at best-effort bulk/profile-processing boundaries,
where they log diagnostics. The token provider replaces invalid cached JWTs, acquires an uncached token
when the cache is absent, and propagates cache infrastructure faults.
The generic HTTP exception handler remains a final safety net.

User-details updates delegate to `UpdateUserDetailsService`, preserving email validation and the
Tech Services call before local changes. Assigned-office and unrestricted-office commands use
separate methods on `UserProfileOfficeService`, sharing profile lookup and modification metadata.
Their handlers retain message-level authorization and transaction boundaries.
Reactivation delegates to `ReactivateUserService`; locked target loading, the hierarchy recheck,
Tech Services, and the local update remain in one transaction. `UserSearchService` owns trusted
search criteria and pagination preparation, and `UserAccountDetailsService` coordinates account
retrieval. Both query services are read-only and are guarded via `@PolicyGuarded` (`CanSearchUsersPolicy`,
`CanViewAccountPolicy`); denied account or active-profile visibility returns a generic 403 response.
The lifecycle service loads and refreshes the target once per deactivation or reactivation transaction,
invokes the outbound step using a DTO, then updates the same locked entity without another lookup.
Reactivation still reads authorization facts before execution and rechecks the refreshed state under
the row lock; these separate reads protect against concurrent deactivation.
Each user is processed in an independent transaction. Internal per-user outcomes distinguish
invalid identifiers, denied access, missing users, downstream failures, rejected operations, and
unexpected system failures; the HTTP response retains its aggregate counts. Expected failures
are logged at `WARN`, unexpected runtime failures at `ERROR`, and remaining users still run.
Multi-firm conversion requires both `EDIT_EXTERNAL_USER` and `CONVERT_USER_TO_MULTI_FIRM` through
the command's `@RequiresPermission(match = ALL)` declaration. `InternalActorOnlyPolicy` requires an
active internal actor profile; the existing self-target and external-target policies also apply.
These checks run at the handler boundary before the write transaction opens.
`ConvertToMultiFirmService` owns the lock-refresh-check-update sequence, including the
already-converted conflict check under the row lock. Active-profile retrieval and profile-list filtering
delegate to the read-only `UserProfileDetailsService`, with shared actor-context validation in
`QueryAuthorisationService` and entity mapping confined to `UserProfileQueryMapper`.
`RefreshSilasStatusHandler` retains scheduling-rejection handling at the submission boundary:
rejected work returns a failure result, while unexpected submission failures propagate.
Failures after asynchronous work starts are logged by the configured uncaught-exception handler;
previously committed batches remain updated.

### OPA version

The OPA sidecar image, bundle-build tooling, CI policy linting, and Testcontainers-backed integration tests
are all pinned to `openpolicyagent/opa:1.23.0` (`deployment/helm/laa-data-user-api/values.yaml`,
`.github/workflows/linter-check.yml`, `.github/workflows/reusable-helm-deploy.yml`,
`.github/scripts/test_opa_deploy.py`, `ProfileTrialDatabaseIntegrationTest`). This is required for OPA's
Compile API data-filtering extensions (`POST /v1/compile/filters/include`, used for row-level UCAST/SQL
filtering), which were only ported into open-source OPA from v1.9.0 onward and do not exist in the
previously pinned 0.68.0 release. The existing Rego policies under `opa/policies` already use the
`future.keywords` style supported unchanged by OPA 1.x, so no policy syntax changes were required.

### OPA decision logs

The sidecar emits a decision log to its own stdout (as structured JSON, consistent with `--log-format=json`)
for every policy query it serves, controlled by the `--set=decision_logs.console=...` sidecar arg (Helm
value `opa.decisionLogs.consoleEnabled`, default `true`). No remote decision log service is configured;
logs stay in the pod's own log stream alongside the application container's. Disabling the value removes the
flag's effect by setting it to `false`, turning decision logging off entirely without changing the bundle
or any other sidecar behaviour.

Before a decision is logged, OPA queries `data.system.log.mask` (`opa/policies/system/log.rego`) and applies
any returned JSON Patch-style operations to the event. This policy redacts the `entra_oid` identifiers sent in
the lifecycle trial's `actor`/`target` facts (`opa/policies/authz/lifecycle.rego`), replacing each with
`"**REDACTED**"` rather than removing it, so a log reader can see masking occurred without exposing the
underlying Entra object identifier. The event's `masked` array lists the JSON pointer paths that were
redacted. Other policies in this bundle do not send `entra_oid`, so the mask is a no-op for them; new
policies that introduce further identifier-like or otherwise sensitive fields should extend
`system.log.mask` rather than relying on callers to withhold them. `opa/tests/system/log_test.rego` covers
the masking rule directly, independent of any specific policy's input shape.

The bundle's `.manifest` declares `roots: ["authz", "filters", "system"]`; `system` must remain listed for
`opa build` to accept `opa/policies/system/log.rego` (OPA rejects any module whose package falls outside
the declared roots).

Each OPA decision log entry also carries the application's own request correlation ID, so a decision can be
joined back to the exact application log lines that produced it. `CorrelationIdFilter` assigns a
`correlationId` to every inbound request (reusing an incoming `X-Correlation-ID` header when present, or
generating a UUID) and stores it in MDC/the Logstash-encoded application logs. `OpaRestClientConfiguration`
reads that same MDC value and attaches it as an `X-Correlation-ID` header on every outgoing OPA request, and
the sidecar is configured with `--set=decision_logs.request_context.http.headers[0]={{ .Values.opa.decisionLogs.correlationIdHeader }}`
(Helm value `opa.decisionLogs.correlationIdHeader`, default `X-Correlation-ID`) so OPA copies that header's
value into each decision log event under `request_context.http.headers["X-Correlation-ID"]`. No Rego policy
input or masking change was needed for this, since OPA's `request_context.http.headers` config captures the
header independently of what a policy's `input` contains.

### OPA lifecycle trial

Deactivate and reactivate commands additionally send the actor's role and permission context and the target's
account, firm, and deactivation facts to the OPA sidecar. OPA applies the same-firm, self-target, external-user,
and reactivation-hierarchy rules in `opa/policies/authz/lifecycle.rego`. OPA returns a structured decision
from `/v1/data/authz/decision` containing `allow` and a typed `reason`. OPA decision logs include the
reason; the application logs denied policy decisions with `reasonCode`, while clients receive a generic
denial. Invalid, inconsistent or unknown decisions fail closed with HTTP 503.
When both engines are enabled, a Java denial can stop the request before OPA is called.
Deploy the updated OPA policy before the application: the policy retains the old boolean endpoint,
whereas the updated application requires the new structured decision endpoint.

Enforcement can be controlled independently with `APP_AUTHORIZATION_OPA_ENABLED` and
`APP_AUTHORIZATION_LEGACY_POLICIES_ENABLED` (or the matching `authorization.opaEnabled` and
`authorization.legacyPoliciesEnabled` Helm values). Application and chart defaults are `true`, but GitHub
deployments override OPA enablement with the `OPA_ENABLED` GitHub Environment variable. Set it to `true`
to enable OPA for that environment; `false` or an unset variable disables it. Other values fail deployment.
When both engines are enabled, both policy sets run. Disabling legacy policies skips them only for commands
that declare an enabled OPA replacement; legacy policies remain enforced for commands without one. If OPA is
disabled, legacy policies are automatically enabled as a fallback. Declared permissions and OAuth scope checks
remain active whichever policy engine is enabled.
Disabling OPA also omits the sidecar, bundle ConfigMap, bundle annotation, and OPA volumes, so Java-only
deployments do not require a policy bundle. The GitHub Environment variable takes precedence over the Helm
values. Older release charts without `authorization.opaEnabled` can only be deployed with OPA disabled.
When enabled, the deployment workflow builds the policy bundle from the selected policy ref and passes it
directly to Helm. Helm stores the content-addressed bundle in an immutable ConfigMap. When disabled, the
workflow skips bundle creation and bundle-specific Helm arguments.
When enabled, OPA's readiness probe checks `/health?bundles=true` on a separate diagnostic listener
on port 8182. The pod is not Ready if OPA is unresponsive or its bundle is not ready; the policy API
remains bound to loopback on port 8181.

Locally, start OPA with the policy directory before running the API:

```bash
opa run --server --addr=127.0.0.1:8181 opa/policies
```

The `OPA_URL` environment variable can override the default `http://localhost:8181`. Policy tests run with
`opa test opa/policies opa/tests -v`. The workflow builds the bundle from the checked-out policy ref and
passes it to Helm without publishing to S3. The OPA sidecar loads the bundle from a shared local volume.
This keeps policy data aligned with the deployed image and allows Helm rollback to restore the matching bundle.

### OPA set-active-profile trial

`PATCH /users/{userEntraObjectId}/active-profile` additionally sends the actor's user type and active
external-profile status, and the target profile's existence, ownership, visibility, and type, to the OPA
sidecar. OPA applies the self-service, ownership, visibility, and external-profile rules in
`opa/policies/authz/set_active_profile.rego`, queried at `/v1/data/authz/set_active_profile/allow`. As with
the lifecycle trial, the existing Java RBAC policy (`SetActiveProfilePolicy`) remains in place; OPA
(`OpaSetActiveProfilePolicy`) is an additional enforcing gate governed by the same
`APP_AUTHORIZATION_OPA_ENABLED`/`APP_AUTHORIZATION_LEGACY_POLICIES_ENABLED` flags described above. Both the
pre-handler check and the post-lock recheck performed after acquiring pessimistic write locks in
`SetActiveProfileService` run both engines when enabled, so a TOCTOU race cannot bypass either policy. Only a
JSON boolean `result` is accepted; an unavailable or malformed OPA response fails closed with HTTP 503.

### OPA app-catalogue permission trial

The app-catalogue queries (`GetAppsQuery`, `GetAppByIdQuery`, `GetAppRolesByAppQuery`, `GetAppRoleByIdQuery`,
`GetRoleAssignmentRestrictionsQuery`) require only the flat `VIEW_LAA_APP_METADATA` permission, with no
attribute-based rules. `OpaViewLaaAppMetadataPolicy` migrates this check to OPA by reusing the same
`role_permission.rego` table and `/v1/data/authz/permissions/caller_permissions` endpoint that backs
`/current-user/permissions`: it sends the actor's `authzRole`-flagged role names and grants access when the
returned permission set contains `VIEW_LAA_APP_METADATA`. No new Rego policy was introduced. As with the other
trials, the existing Java RBAC permission check remains in place as an additional, unconditional gate; OPA is
an additive enforcing gate governed by the same `APP_AUTHORIZATION_OPA_ENABLED`/
`APP_AUTHORIZATION_LEGACY_POLICIES_ENABLED` flags. An unavailable or malformed OPA response fails closed
with HTTP 503.

### OPA UCAST row filtering for user search

`GET /api/v1/queries/users` (`SearchUsersQuery`) uses OPA's Compile API when OPA is enabled to decide, row-by-row, which
`EntraUser` records the actor may see, replacing the previous hand-written JPQL firm/user-type visibility
branches. `UserSearchVisibilityResolver` sends the actor's internal/external type, firm, and
`canViewInternalUsers`/`canViewExternalUsers` permission facts to
`POST /v1/compile/filters/user_search_include` (`opa/policies/filters/user_search.rego`) with
`Accept: application/vnd.opa.ucast.all+json`. OPA replies with one of three outcomes, modelled by
`UserSearchVisibilityFilter`: `AllowAll` (no filter needed), `DenyAll` (the query is never executed; the
handler returns an empty page), or `Conditional` (a UCAST query fragment that must be applied as a filter).
`UcastPredicateTranslator` is a generic, field-scoped translator from UCAST (`and`/`or`/`not` compounds and
`eq`/`ne`/`in`/`nin`/`lt`/`lte`/`gt`/`gte`/`contains`/`startswith`/`endswith` field operators) into JPA
Criteria `Predicate`s; it fails closed if OPA returns a field name or operator the caller has not explicitly
bound. `UserSearchSpecificationMapper` binds the fields this policy can emit (`row.user_type`,
`row.firm_id`, `row.multi_firm_user` and `row.active_profile`) to the corresponding JPA paths, coercing UCAST's
string scalars into the target Java types (enum, `UUID`), and combines the resulting visibility
predicate with the existing free-text, firm, user-type, status, and app-role search filters in a single
`Specification<EntraUser>`, preserving `SELECT DISTINCT`/`COUNT(DISTINCT)` semantics via `query.distinct(true)`.
Internal actors with `VIEW_INTERNAL_USER` see internal users, and those with `VIEW_EXTERNAL_USER`
see external users across all firms. External actors with `VIEW_EXTERNAL_USER` see external users,
only when they have an external profile in the actor's current firm. For multi-firm users, that
profile must be active; an inactive profile in the actor's firm does not grant visibility.
An external actor without a current firm sees no users. Accounts cannot have both internal and external
profiles. Deploy the application with the new field bindings before the updated OPA policy; the older
policy does not enforce the active-profile restriction during the rollout.
Profile-less `EntraUser` rows (no `UserProfile` at all) are never returned by this search: the
specification unconditionally requires a joined `UserProfile` row, independent of the visibility
filter (including `AllowAll`), since `UserProfileSummaryView` has no profile to describe for them.
`multi_firm_users_filter=true` restricts results to `EntraUser`s flagged `multiFirmUser`.
`firm_admin_filter=true` restricts results to users whose active profile holds an `AppRole` with
`authzRole=true` and name `FIRM_USER_MANAGER` (`AuthzRole.FIRM_USER_MANAGER`), checked via an `EXISTS`
subquery to avoid row duplication from the many-to-many `appRoles` join. Both filters combine with
every other search predicate and the visibility filter using AND.
When `APP_AUTHORIZATION_OPA_ENABLED=false` (or Helm `authorization.opaEnabled: false`), the
`UserSearchJavaVisibilityPolicy` builds equivalent row filters in Java, so user search continues to work
without an OPA sidecar. The same row visibility rules apply in either mode.
`EntraUserQueryRepository` now exposes `findAll(Specification<EntraUser>, Pageable)` rather than the removed
JPQL `searchUsers` queries. `CanSearchUsersPolicy`'s own RBAC check (whether the actor may call this endpoint
at all) is unchanged by this work; only the row-level visibility filtering it previously expressed in JPQL has
moved to OPA.

### Current caller permissions

`GET /current-user/permissions` resolves UI permissions from a validated JWT's `roles` claim,
for example `"roles": ["Global Admin", "External User Manager"]`. The caller must have the
`user_data.read` or `user_data.admin` OAuth scope. This self-call accepts no target user or roles
from request parameters. A dedicated stateless security chain uses the configured JWT decoder
without the database-backed actor converter; other endpoints keep their existing authentication.
Unlike actor-based queries, this JWT-only self-call delegates directly to a read-side service:
scope validation protects the entry point, and OPA owns permission resolution. The service suspends
transactions while calling OPA rather than opening a read-only database transaction.

The API posts `{"input":{"roles":[...]}}` to OPA at
`/v1/data/authz/permissions/caller_permissions`. `opa/policies/authz/role_permission.rego` owns
the application/role-to-permission mapping. Role names are exact, case-sensitive display names,
as issued in the trusted JWT; the supplied names are unique across the mapped applications.
Duplicate roles and permissions are deduplicated. Unknown roles grant nothing; recognised roles
still contribute their permissions. Missing, malformed, empty, or entirely unknown roles deny access.
The mapping is explicit: an administrator does not inherit permissions absent from its listed grants.

OPA returns `{"result":{"allow":true,"permissions":["EDIT_EXTERNAL_USER","VIEW_EXTERNAL_USER"]}}`
on success, or `{"result":{"allow":false,"permissions":[]}}` on denial. The API returns
HTTP 200 with `{"permissions":[...]}` (sorted and deduplicated), a generic 403 on denial,
401 for a missing or invalid JWT, or 503 for an OPA outage or malformed/inconsistent decision.
The response contains at most 100 distinct permissions; an OPA decision exceeding that limit
fails closed with 503. The policy tests guard the mapping against exceeding this limit.
No database lookup, database transaction, or database fallback is used by this flow.
This endpoint always requires OPA, independently of the lifecycle trial feature flags; deployments
without an available OPA sidecar/bundle cannot resolve permissions and receive 503.

The response uses `Cache-Control: no-store` to prevent HTTP cache storage. The UI can explicitly
save the result alongside its session identifier and refresh it on re-login; the API does not
create a session. Session caching can show stale controls after role changes or a bundle deployment.
These permissions are UI hints, not an authorisation credential: backend query/command checks remain
authoritative, and the UI must handle 403 responses gracefully. JWT roles themselves remain unchanged
until a new token is issued, even if server-side role assignments change.

Run policy checks with `opa test opa/policies opa/tests -v`.

### OPA profile and role-management trial

The following additional endpoints use the independently controlled Java and OPA engines:

| Method | Path | Purpose |
|---|---|---|
| GET | `/api/v1/queries/user-profiles` | Filter and paginate visible profiles |
| GET | `/api/v1/queries/user-profiles/{userProfileId}` | Read a visible profile, including roles and offices |
| GET | `/api/v1/queries/user-profiles/{userProfileId}/assignable-roles` | List the full relevant role set per app, flagging roles already held (`assigned=true`) vs. additionally grantable (`assigned=false`) |
| POST | `/api/v1/commands/user-profiles/assign-app-roles` | Add roles without removing existing roles |
| POST | `/api/v1/commands/user-profiles/update-app-roles` | Replace roles for explicitly listed applications |

Queries require `user_data.read` or `user_data.admin`; commands require `user_data.admin`.
These actor-based endpoints retain database-backed authentication. A shared, read-only facts loader
materialises trusted actor/target profiles, the role catalogue, role permissions and `role_assignment`
restrictions in a short transaction. The resolver then calls `/v1/data/authz/trial` without a database
transaction. The pure entry-point policy authorises this decision and the interceptor binds its immutable
plan into the message; caller-supplied plans are never trusted.

`opa/policies/authz/profile_trial.rego` uses the bundle's `role_permission.rego` mapping, not database
permission grants. Java still evaluates the database mapping for comparison and fallback. With both
engines enabled, both must allow and their filters are intersected, never unioned. OPA-only mode enforces
OPA while still comparing Java; Java-only mode makes no OPA call. Both flags off falls back to Java.
An OPA outage or malformed decision fails closed with 503 whenever OPA is enabled, without Java fallback.
This does not replace Java authorisation on unrelated endpoints or alter the JWT-only permissions endpoint.

Internal callers need the relevant internal/external view permission. External callers are restricted to
external profiles in their own firm and need `VIEW_EXTERNAL_USER`. Database predicates apply these
constraints **before** pagination and combine client filters with AND. Page selection and batched detail
hydration share a short repeatable-read transaction. Search supports name/email, firm name/ID, user type,
SiLAS status, Entra application client ID (`app_id`), SiLAS role ID (`app_role_id`), office account code
(`office_id`), and the multi-firm/firm-admin toggles. Pages contain at most 100 results.
The firm-admin toggle tests for an authorisation role independently of application and role filters.
Profile search and non-paginated profile summaries return the SiLAS profile status; search uses the same
status for filtering.
`sort_by` accepts `id`, `createdDate`, `userType`, `fullName`, `firmName`, `email` or `silasStatus` with optional
`,asc`/`,desc`, and may be repeated. `fullName` orders by first name then last name; firm and user joins are
always `LEFT` so firm-less internal profiles are never excluded when sorting. `userType` does not sort
alphabetically: it ranks by business priority ascending as external single-firm, external multi-firm, then
internal (reverse the order with `,desc`), built as a single `ORDER BY` inside the query specification so it
composes with the other sort keys and the required `id` tie-break.
Missing and inaccessible target profiles return the same generic 403. The final detail read discards
previously managed entities before checking the target's firm and type, including when Open EntityManager
in View is enabled.

Assignment requires `ASSIGN_INTERNAL_USER_ROLES` or `ASSIGN_EXTERNAL_USER_ROLES` for actual additions.
Actual removals require the corresponding REMOVE permission. Enabled applications, user/firm-type
compatibility and permitted assigning authorisation roles constrain additions and assignable-role results.
Empty compatibility/assignment restrictions mean unrestricted. Removal does not require the removed
role to remain assignable. Unknown/mismatched role/application identifiers deny access.
Updates preserve unmentioned applications; an empty role list clears a listed application. Repeated
application entries are invalid. No-op requests require no change permission and do not enqueue messages.
Update responses contain the requested final roles only, not roles from unmentioned applications.

After authorisation, the command acquires deterministic profile locks and catalogue read locks, reloads
trusted facts and requires the snapshot to match. A short serialisable transaction commits the role changes.
Changed facts or concurrent serialisation conflicts return a generic 409; clients should refresh before retrying.
No database lock is held during an OPA or SQS call. The catalogue lock is intentionally coarse for this trial;
measure contention before broad rollout.

Only changes to legacy-synchronised responsibilities create CCMS messages, including an empty responsibility
list when the final role is removed. Existing application-to-SQS configuration and retry behaviour are reused.
Notifications are sent only after the role-change transaction commits, so a failed SQS send does not roll back
the role update. HTTP 200 confirms the local role commit and immediate notification attempt, not downstream
processing. A failed send sets the profile sync flag unsuccessful; the existing scheduled profile sync
can retry applications that still have legacy-synchronised roles. There is no durable outbox: a failed
notification after removal of the final legacy-synchronised role is not automatically retried.
Concurrent changes can deliver notifications out of commit order, and a later successful change can
mark the profile synchronised despite an earlier failed notification for another application. CCMS can
therefore retain or regain revoked responsibilities; this trial requires operational reconciliation
until durable, ordered per-application delivery is implemented.

`opa_trial_decision` structured events include operation, actor/target identifiers, typed reason, both
engines' results/filters, mismatch indicator and evaluation duration. Denials and mismatches are WARN.
Database-backed tests exercise real OPA/Java parity, protected transitions, rollback, and transaction-free
remote calls; Rego tests cover policy decisions. These are not deployment evidence:
measure zero discrepancies, at most 500 ms added end-to-end latency and a healthy zero-downtime policy
rollout within ten minutes in a deployment-equivalent environment.

### Using existing permissions and policies

`ReactivationPolicyInputResolver` loads active state and the recorded deactivation type with one
lookup after permission and global-policy checks. `ReactivationHierarchyPolicy` evaluates that
immutable context without persistence access. An empty deactivation type represents legacy,
unattributed deactivation, not `NONE`: firm user managers remain unable to reactivate legacy
accounts. Authorization roles are mapped to `AuthzRole` only from roles marked `authzRole`.
`DeactivationTypeResolver` applies the same filtering and enum-based hierarchy; ordinary application
roles with matching names do not affect the recorded deactivation type.
The reactivation handler repeats the same hierarchy check under the target row lock before
calling Tech Services, so a changed deactivation type cannot bypass the hierarchy.
Multi-firm conversion also refreshes its target after acquiring the write lock, so state cached
by pre-handler policies cannot bypass the already-converted check.

User and profile lookups use `UserNotFoundException` and `UserProfileNotFoundException` with
identifier-based, fixed message templates for server-side diagnostics. Missing users or profiles
and existing but inaccessible accounts or active profiles return the same generic 403 Problem Detail,
without returning account, firm, role, or profile details. Typed user/profile not-found exceptions
map to this response on both command and query paths to conceal resource existence.
Firm and other resource not-found responses remain 404. Profile-list queries continue filtering
inaccessible profiles.
Security filters and exception advice share the forbidden response type, title, and detail through
`ForbiddenResponseConstants`; actor-profile diagnostics use named `InvalidActorContextException` factories.

### Using existing permissions and policies

Put `@RequiresPermission` on the message and include any applicable message-specific policies.
The global firm-scope policy is automatic when the message implements its target capability;
do not also add that global policy to the annotation.

```java
@Builder
@RequiresPermission(value = Permission.DISABLE_EXTERNAL_USER,
        policies = {
            NotSelfTargetPolicy.class,
            ExternalTargetOnlyPolicy.class
        })
public record DeactivateUserCommand(
        UUID userEntraObjectId,
        DeactivateUserReason deactivateReason
) implements TargetsUser {

    @Override
    public UUID targetUserEntraObjectId() {
        return userEntraObjectId;
    }
}
```

For multiple permissions, select whether one or all must be held:

```java
@RequiresPermission(
        value = {Permission.EDIT_USER_DETAILS, Permission.EDIT_USER_FIRM},
        match = RequiresPermission.Match.ALL)
public record UpdateUserCommand(...) {
}
```

Use the target capability that matches the actual resource being acted on. If none of the existing
capabilities fit, define a small capability interface in `security.rbac` and implement it on
messages that expose that target. The interface should provide the identifier or attributes needed
by the policy; avoid making policies depend on unrelated command fields.

### Adding a permission

1. Add the permission name to `model.Permission`.
2. Annotate the relevant command/query message with `@RequiresPermission` and choose `ANY` or
   `ALL` if the default `ANY` does not express the requirement.
3. Ensure the intended application app roles are granted this permission in the role/permission
   configuration used to build the actor's active-profile roles. Adding an enum value or annotation
   alone does **not** grant it to any role. Update `ADMIN_PERMISSIONS` or
   `DELEGATE_FIRM_ACCESS_PERMISSIONS` only if the new permission is intentionally part of those
   named groups.
4. Add authorization tests for both allowed and denied actors. Include a test that verifies the
   handler is not invoked on denial where appropriate.

### Adding a message-specific policy

Implement `AuthorizationPolicy<M>` as a Spring bean, normally under
`application.command.policy` or `application.query.policy` for the relevant CQRS side. The
message type (or a target capability such as `TargetsUser`) is the generic parameter. Use the
side's service/repository boundary to read the facts required for the decision, and return a
specific `PolicyDenialReason` without logging sensitive request data. For policies requiring
multiple related facts, register an `AuthorizationPolicyInputResolver<M, C>` in the service
boundary and evaluate the immutable context `C` instead. The resolver declares the policy class,
accepted message type, and trusted lookup; contexts must not be supplied by callers.

```java
@Component
public class TargetBelongsToActorPolicy implements AuthorizationPolicy<TargetsUser> {

    private final UserCommandService userCommandService;

    public TargetBelongsToActorPolicy(UserCommandService userCommandService) {
        this.userCommandService = userCommandService;
    }

    @Override
    public PolicyDecision evaluate(TargetsUser message, AuthenticatedEntraUser actor) {
        UUID actorFirmId = Optional.ofNullable(actor.activeProfile())
                .map(AuthenticatedUserProfile::firmId)
                .orElse(null);
        if (actorFirmId == null) {
            return PolicyDecision.deny(PolicyDenialReason.PROVIDER_ADMIN_NO_ACTIVE_FIRM);
        }
        return userCommandService.findActiveFirmId(message.targetUserEntraObjectId())
                .filter(actorFirmId::equals)
                .isPresent()
                ? PolicyDecision.allow()
                : PolicyDecision.deny(PolicyDenialReason.TARGET_USER_OUTSIDE_ACTOR_FIRM);
    }
}
```

The policy example assumes imports for `AuthenticatedUserProfile`, `Optional`, and `UUID`.

Then list it on the message's `@RequiresPermission`:

```java
@RequiresPermission(value = Permission.EDIT_USER_DETAILS,
        policies = TargetBelongsToActorPolicy.class)
public record UpdateUserDetailsCommand(...) implements TargetsUser {
    // Implement targetUserEntraObjectId() for the relevant target ID.
}
```

Use `@PolicyGuarded(policies = ...)` only when the message has policy checks but genuinely has no
permission requirement. Do not combine `@PolicyGuarded` and `@RequiresPermission` on one message.
Prefer a permission whenever one applies.

### Adding a global policy

Use `GlobalAuthorizationPolicy<M>` only for a rule that should apply to every guarded message of a
given capability. Implement `appliesTo` to select the relevant actors/messages and `evaluate` to
make the decision. Register it as a Spring `@Component`; it is discovered automatically. Keep
global rules broad and stable—action-specific rules belong in `@RequiresPermission(policies = ...)`.
Global policies run after a required permission check and before message-specific policies.

### Required coverage and checks

ArchUnit prohibits command/query cross-dependencies, handler-to-handler dependencies, and
service dependencies on handlers or controllers. Query handlers must delegate to query services
instead of accessing repositories directly, and only query controllers may call query handlers.
Regression tests cover rejected dependencies in both CQRS directions and allow independent handlers.

Every command must declare either `@RequiresPermission` or `@PolicyGuarded`; the ArchUnit
`every_command_must_declare_its_authorisation` rule enforces this. Add tests for a granted decision,
each denial path, and the global-policy behavior relevant to the target capability. Run the
focused policy/handler tests and the architecture test when introducing or changing access control.

---

## Docker

To build the Docker image locally:
```bash
docker build -t laa-data-user-api .
```

---

## Releases

Pushes to `main` deploy automatically to `development` (`.github/workflows/deploy_dev.yml`), building a fresh image tagged with the commit SHA.

To deploy the current `main` commit to `test` without creating a release, wait for its development image build to complete, then run `Deploy Main to Test` (`.github/workflows/deploy_test.yml`) from the Actions tab with the `main` branch selected. It deploys the existing SHA-tagged image and the chart and policies from that same commit; it does not rebuild the image. The run checks the image before changing the release and fails if it is inaccessible. Helm rolls back an unsuccessful upgrade. This check does not prevent the registry from deleting the image after deployment; the image must remain available for replacement pods.

Deploying a specific, already-tested release to `test` or `prod` is a separate, manual two-step process — the same image built for dev is promoted, nothing is rebuilt:

1. **Cut a release** — tag a commit already on `main`:
   ```bash
   git tag v1.2.0 <commit-sha>
   git push origin v1.2.0
   ```
   Pushing a `v*.*.*` tag triggers `.github/workflows/release.yml`, which re-tags that commit's existing ECR image (`:<sha>`) as `:v1.2.0` — it fails if that commit was never deployed to dev, since the source image wouldn't exist yet.

2. **Deploy the release** — manually run `.github/workflows/deploy_release.yml` from the Actions tab (`Deploy Release` → `Run workflow`), choosing:
   - `environment`: `test` or `prd`
   - `version`: the tag from step 1, e.g. `v1.2.0`

   This runs `helm upgrade --install` against that environment's Cloud Platform namespace, using the chart at `deployment/helm/laa-data-user-api` with `values.yaml` layered under `values-test.yaml`/`values-prd.yaml`. `prd` runs are gated by whatever GitHub Environment protection rules (e.g. required reviewers) are configured on the `prd` environment.

> **Note:** the `prd` Cloud Platform namespaces and their GitHub Environment secrets aren't provisioned yet — see the TODO list below.

---

## Environment Variables

The application relies on several environment variables for configuration. Below is a list of the variables currently configured in the project:

<details>
<summary>Click to expand</summary>

| Variable Name                       | Description                                                                                                                                       | Default Value             | Source                                                             |
|-------------------------------------|---------------------------------------------------------------------------------------------------------------------------------------------------|---------------------------|--------------------------------------------------------------------|
| `POSTGRES_DB_ADDRESS`               | The host address for the Postgres database.                                                                                                       | `localhost`               | K8s Secret `rds-postgresql-instance-app-output`                    |
| `POSTGRES_DB_NAME`                  | The name of the Postgres database.                                                                                                                |                           | K8s Secret `rds-postgresql-instance-app-output`                    |
| `POSTGRES_USERNAME`                 | The username to authenticate with Postgres.                                                                                                       | `postgres`                | K8s Secret `rds-postgresql-instance-app-output`                    |
| `POSTGRES_PASSWORD`                 | The password to authenticate with Postgres.                                                                                                       | `postgres`                | K8s Secret `rds-postgresql-instance-app-output`                    |
| `AZURE_TENANT_ID`                   | The Azure AD tenant ID, used to validate inbound JWTs.                                                                                            | None                      | K8s Secret `laa-data-user-api-azure-tenant-secret-k8s`             |
| `AZURE_CLIENT_ID`                   | The Azure AD client (app) ID (UUID). Used for outbound auth only; not used for audience validation.                                               | None                      | K8s Secret `laa-data-user-api-azure-client-id-k8s`                 |
| `AZURE_APP_URI`                     | The App URI configured in the Entra app registration. Must match the `aud` claim in inbound OBO tokens.                                           | `api://laa-user-data-api` | Helm value                                                         |
| `TECH_SERVICES_AZURE_SCOPE`         | The Azure AD scope for the Tech Services API.                                                                                                     | None                      | Helm value (GitHub Actions var)                                    |
| `TECH_SERVICES_AZURE_CLIENT_ID`     | The Azure AD client ID for the Tech Services API.                                                                                                 | None                      | GitHub Actions secret                                              |
| `TECH_SERVICES_AZURE_CLIENT_SECRET` | The Azure AD client secret for the Tech Services API.                                                                                             | None                      | GitHub Actions secret                                              |
| `TECH_SERVICES_TENANT_ID`           | The Azure AD tenant ID for the Tech Services API.                                                                                                 | None                      | GitHub Actions secret                                              |
| `TECH_SERVICES_BASE_URL`            | The base URL for the Tech Services API.                                                                                                           | None                      | GitHub Actions secret                                              |
| `OPA_URL`                           | Base URL for the local OPA sidecar used by lifecycle authorization.                                                                               | `http://localhost:8181`   | Helm value / environment variable                                  |
| `OPA_S3_BUCKET_NAME`                | OPA policy bucket name, exposed to the API container in dev and test.                                                                              | None                      | K8s Secret `s3-bucket-opa`, key `bucket_name`                      |
| `SLACK_WEBHOOK_URL`                 | Slack Incoming Webhook URL the `laa-data-user-api-uptime-check` CronJob posts to on a failed external health check. Not consumed by the main app. | None                      | K8s Secret `slack-alert-webhook-secret`                            |
| `TECH_SERVICES_CALLS_ENABLED`       | Whether to enable calls to the Tech Services API.                                                                                                 | `false`                   | Not yet wired into the Helm chart (`application.yml` default only) |
| `TECH_SERVICES_LAA_BUSINESS_UNIT`   | The business unit for the Tech Services API.                                                                                                      | `laa`                     | Not yet wired into the Helm chart (`application.yml` default only) |
| `TECH_SERVICES_REQ_READ_TIMEOUT`    | The read timeout for the Tech Services API.                                                                                                       | `30`                      | Not yet wired into the Helm chart (`application.yml` default only) |
| `TECH_SERVICES_REQ_CONNECT_TIMEOUT` | The connect timeout for the Tech Services API.                                                                                                    | `30`                      | Not yet wired into the Helm chart (`application.yml` default only) |

Note there are two distinct Azure AD app registrations in play here, each with its own credentials: the values under `AZURE_*` validate JWTs presented *to* this API (inbound), while `TECH_SERVICES_AZURE_*`/`TECH_SERVICES_TENANT_ID` authenticate this API's outbound calls *to* the Tech Services API. There's currently no `AZURE_CLIENT_SECRET` — the inbound-validation app registration only needs the tenant and client ID.

The `OPA_S3_BUCKET_NAME` secret reference is enabled for dev and test via `opa.bucketSecretName`. The secret and its `bucket_name` key must exist before deploying there. Production omits the reference until its bucket is provisioned. The variable does not itself configure OPA bundle loading.

> **Orphaned secret:** a Kubernetes Secret named `laa-data-user-api-azure-client-secret-k8s` also exists in the namespace,  However, nothing in this repo — chart or code — consumes it: there's no `secretKeyRef` for it in `templates/deployment.yaml`, and no `AZURE_CLIENT_SECRET` env var or `@Value` binding anywhere in the codebase (the only client secret actually read by the code is `TECH_SERVICES_AZURE_CLIENT_SECRET`, bound by `TechServicesProperties` and consumed by `TechServicesAuthConfig`).
</details>

### Adding a New Environment Variable

Deployment config flows: GitHub Actions secret/variable → `.github/workflows/reusable-helm-deploy.yml` → `deployment/helm/laa-data-user-api/values.yaml` → the chart's `templates/deployment.yaml` → the container env var → (optionally) `application.yml`. Which files you need to touch depends on whether the value is sensitive/deploy-time-only, or just ordinary static config.

**Case A — it's a secret, or its value is only known at deploy time** (e.g. an API key, or something CI computes like the image tag):

1. Add the GitHub Actions secret (or `vars.*` variable) in the relevant Environment(s) — Settings → Environments → `development`/`test`/`prd`.
2. In `.github/workflows/reusable-helm-deploy.yml`, in the "Generate values-secrets.yaml" step, add one line to the `yq eval` pipeline (e.g. `| .newThing = strenv(NEW_THING)`) and one line to that step's `env:` block (e.g. `NEW_THING: ${{ secrets.NEW_THING }}`).
3. Add the default in `deployment/helm/laa-data-user-api/values.yaml`.
4. Add the container env entry in `deployment/helm/laa-data-user-api/templates/deployment.yaml`.
5. Reference it in `src/main/resources/application.yml` if Spring needs to read it.

**Case B — it's an ordinary, non-sensitive value whose value is already known** (not computed by CI):

1. Add it directly to `deployment/helm/laa-data-user-api/values.yaml` (default) and/or `values-dev.yaml`/`values-test.yaml`/`values-prd.yaml` (per-environment override) — the same pattern already used for `ingress.className`/`allowlist.groups`.
2. Add the container env entry in `templates/deployment.yaml`.
3. Reference it in `application.yml` if needed.

Prefer Case B whenever possible — it needs no GitHub secret and no workflow changes, and the value stays visible and diffable in the PR that introduces it rather than living in GitHub Settings. Reach for Case A only when the value is genuinely sensitive or can't be known until deploy time.

**Case C — the value already exists as a Kubernetes Secret in the namespace, provisioned outside this repo:**

Some values never pass through Helm or GitHub Actions at all — they're read straight from a Kubernetes `Secret` object that already exists in the Cloud Platform namespace, via `secretKeyRef` in `templates/deployment.yaml`. For example:

```yaml
- name: AZURE_TENANT_ID
  valueFrom:
    secretKeyRef:
      name: laa-data-user-api-azure-tenant-secret-k8s
      key: AZURE_TENANT_ID
```

These Secrets are created by Terraform in the [`cloud-platform-environments`](https://github.com/ministryofjustice/cloud-platform-environments) repo. The Secret's *value* is populated separately — for the RDS credentials (`rds-postgresql-instance-app-output`) this happens automatically when the RDS instance is provisioned; for the Azure app-registration values (`laa-data-user-api-azure-tenant-secret-k8s`, `laa-data-user-api-azure-client-id-k8s`) the value is set/updated manually via the AWS console (Secrets Manager), and the External Secrets Operator (ESO) in the Kubernetes cluster manages the synchronisation to the Kubernetes Secret, which Kubernetes then mounts into the pod as an env var on the next rollout.

Use this pattern only for values that are already being provisioned this way at the infrastructure level — it's not something you can opt into for an arbitrary new variable from within this repo alone; it requires a corresponding change in `cloud-platform-environments` first. To add one:

1. Add/confirm the Secret and its key exist in the namespace (via `cloud-platform-environments`, or check with `kubectl get secret <name> -n <namespace> -o yaml`).
2. Add the `secretKeyRef` env entry in `deployment/helm/laa-data-user-api/templates/deployment.yaml`, pointing at that Secret's name/key.
3. Reference it in `application.yml` if Spring needs to read it.

Unlike Case A, there's no GitHub Actions secret and no `values-secrets.yaml` entry — the value never touches CI at all, and updating it in AWS doesn't require a deploy (the running pod picks it up on its next restart/rollout, once Cloud Platform's sync has run).

---

## Contracts Library (`laa-data-user-api-contracts`)

This repo publishes a lightweight JAR containing shared request/response POJOs used by both `laa-data-user-api` and its consumers (e.g. `laa-landing-page`). It has no Spring dependencies, only `jakarta.validation-api`.

### Structure

```
contracts/
├── build.gradle
└── src/main/java/uk/gov/justice/laa/datauserapi/contracts/
    ├── DeactivateUserReason.java           ← enum
    ├── request/
    │   ├── DeactivateUserRequest.java
    │   └── ActivateUserRequest.java
    └── response/
        └── UserProfileDetailResponse.java
```

### Publishing a new version

1. Update the version in `contracts/build.gradle`:
   ```groovy
   version = '1.1.0'
   ```

2. Commit and push the change to `main`.

3. Tag the commit using the `contracts/v*.*.*` convention and push:
   ```bash
   git tag contracts/v1.1.0
   git push origin contracts/v1.1.0
   ```
   Pushing the tag triggers `.github/workflows/publish-contracts.yml`, which runs `./gradlew :contracts:publish` and uploads the JAR to GitHub Packages at `maven.pkg.github.com/ministryofjustice/laa-data-user-api`.

> You can also trigger the publish manually from the Actions tab → **Publish Contracts** → **Run workflow**, which is useful for re-publishing without cutting a new tag.

### Consuming in a downstream repo

Add the GitHub Packages repository and pin the version. In `laa-landing-page/build.gradle`:

```groovy
repositories {
    maven {
        name = 'GitHubPackages'
        url = uri('https://maven.pkg.github.com/ministryofjustice/laa-data-user-api')
        credentials {
            username = System.getenv('GITHUB_ACTOR') ?: project.findProperty('gpr.user')
            password = System.getenv('GITHUB_TOKEN') ?: project.findProperty('gpr.token')
        }
    }
}

ext {
    dataUserApiContractsVersion = "1.1.0"   // ← bump this line to upgrade
}

dependencies {
    implementation "uk.gov.justice.laa:laa-data-user-api-contracts:${dataUserApiContractsVersion}"
}
```

For local development, add credentials to `~/.gradle/gradle.properties` (never commit this file):
```properties
gpr.user=your-github-username
gpr.token=your-classic-token-with-read:packages-scope
```

### Versioning policy

| Change type                             | Version bump | Example           |
|-----------------------------------------|--------------|-------------------|
| Bug fix, no API surface change          | Patch        | `1.0.0` → `1.0.1` |
| New optional field added to a record    | Minor        | `1.0.0` → `1.1.0` |
| Field removed, renamed, or type changed | **Major**    | `1.0.0` → `2.0.0` |

Breaking changes (major bumps) require coordinating with all consumers before merging.

---

## ZAP active scan

The [active-scan workflow](.github/workflows/zap-active.yml) runs authenticated read/write and anonymous checks against fresh, network-isolated API/PostgreSQL instances using synthetic data; integration-dependent writes are excluded. Reports are uploaded per pass. The workflow produces a combined job summary, and scheduled runs send one combined Slack notification with counts and status for each pass. Counts are per pass and may overlap; missing reports are marked explicitly.

## TODO 

> This section is a work in progress, it currently only contains immediate baseline goals

- [x] Integrate Database 
- [x] Add OpenAPI/Swagger documentation generation.
- [ ] Add IRSA
- [x] Fix deployment serviceaccount name
- [ ] API Authentication
- [x] Dependabot configuration
- [x] Sentry configuration
- [x] Checkstyle configured
- [x] Grafana / Prometheus configuration
- [x] AlertManager configuration
- [x] CodeQL configuration
- [x] Linter check configuration
- [x] ASH scan configuration
- [x] Branching strategy setup & promotion pipeline configured
- [x] GitGuardian configuration
- [x] GitLeaks configuration
- [x] Trufflehog configuration
- [x] Snyk configuration
- [ ] Test coverage on PRs setup
- [x] ZAP scan setup
- [x] Pingdom setup
