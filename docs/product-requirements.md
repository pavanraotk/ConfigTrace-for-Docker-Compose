# Product requirements: ConfigTrace for Docker Compose

| | |
|---|---|
| Version | 0.1.2, in development |
| Status | 0.1.1 is released on GitHub and uploaded to the JetBrains Marketplace, awaiting review. 0.1.0 was tried by hand in IntelliJ IDEA 2026.3 on macOS |
| Platform | IntelliJ IDEA 2025.3+, subject to Plugin Verifier |
| Business model | Free and open source |

## Vision

Understand why a Docker Compose service receives a particular environment variable, where it originated
and what overrides it, without starting a container or leaving IntelliJ.

This is not another `.env` editor or Docker management tool. It is a visual configuration debugger that
combines service-level comparison, source navigation, precedence explanations and privacy.

## Proposed interface

| Variable | api | worker | Status |
|---|---|---|---|
| DB_HOST | postgres | postgres | Same |
| LOG_LEVEL | DEBUG | INFO | Different |
| DB_PASSWORD | •••••• | •••••• | Masked |
| API_TOKEN | Unset | •••••• | Missing |
| APP_PORT | 8080 | Absent | Different |

Selecting a cell explains it:

```text
LOG_LEVEL → api
  compose.yaml:18   environment: DEBUG   Winner
  api.env:4         LOG_LEVEL=INFO       Overridden
```

The implemented tool window follows this proposal and reuses interaction patterns from ConfigTrace for Spring Boot.

## P0 functional requirements

All of these are implemented and covered by automated tests. Tried by hand in IntelliJ IDEA 2026.3.2 on 31 December 2026:
selecting values, jumping to source, the Different and Missing filters, reveal and mask, refresh, merging an override
file, choosing Compose and interpolation files, returning to the default `.env`, search, masked copy, and the override
and IntelliJ environment toggles.

The native macOS file dialog hid `.env` files. The choosers now use IntelliJ's own dialog, which shows hidden files. That
change was rechecked by hand.

That session also found three interface issues, since fixed, covered by tests and rechecked by hand:

- Long warnings and explanations now wrap instead of needing horizontal scrolling.
- A revealed row now shows its real status, Same or Different, instead of "Masked".
- The Missing filter now includes variables shown as Absent. Their status stays Different, as in the example above.

| ID | Requirement | Where |
|---|---|---|
| FR-01 | Select a local Compose configuration file | Tool window |
| FR-02 | Detect services and their environment declarations | `core` |
| FR-03 | Support `.env` and explicitly selected interpolation environment files | `core`, tool window |
| FR-04 | Support multiple service `env_file` entries | `core` |
| FR-05 | Support map and list forms of `environment` | `core` |
| FR-06 | Display Compose-defined environment values across services | Tool window |
| FR-07 | Explain winning and overridden declarations | `core`, tool window |
| FR-08 | Navigate to the source file and line | Tool window |
| FR-09 | Detect interpolation versus injection mismatches | `core` |
| FR-10 | Distinguish absent, empty, unset, defaulted and unknown values | `core` |
| FR-11 | Mask sensitive values by default | `core`, tool window |
| FR-12 | Report unsupported or ambiguous configurations | `core` |
| FR-13 | Search, filter and copy sanitised comparison rows | Tool window |
| FR-14 | Refresh analysis without modifying project files | Tool window |
| FR-15 | Merge the default override file, as `docker compose up` does | `core`, tool window |
| FR-16 | Use IntelliJ's own environment variables only if the user opts in | `compose-adapter`, tool window |

## Added in 0.1.2

Covered by automated tests. None of these change how values are resolved or verified.

| ID | Requirement | Where |
|---|---|---|
| UX-001 | Case-insensitive search by variable name, combined with the filters. Values are never searched | Tool window |
| UX-002 | Optional grouping by the text before the first underscore, if at least two variables share it. One level, and described as grouping by name only | `core`, tool window |
| UX-003 | Flat and grouped views, Expand All and Collapse All. The chosen view is remembered per project; closed groups are remembered until the project closes. Search opens closed groups | Tool window |
| UX-004 | Each group counts all its different, missing, unknown, masked, unverified and same variables, including those filtered out | `core`, tool window |
| UX-005 | A permanent notice states what the analysis does not cover | Tool window |
| UX-006 | The explanation says that Docker Compose verified the value, and that the sources are ConfigTrace's own analysis | `core` |

Sorting by column is available in the flat view only, because it would separate variables from their group.

## Non-functional requirements

| Area | Requirement |
|---|---|
| Privacy | Local processing, no telemetry |
| Security | No raw secret values in logs, persisted state or clipboard exports |
| Accuracy | Supported results must match the native Compose reference |
| Performance | Target analysis within two seconds for ordinary projects |
| Reliability | No IDE freezing; background processing and cancellation |
| Compatibility | IntelliJ IDEA 2025.3+, subject to Plugin Verifier |
| Safety | Never start, build or pull containers |

## Acceptance cases

Implemented in `compose-adapter/src/test/.../AcceptanceTest.java`. Results are in the
[feasibility spike](feasibility-spike.md#acceptance-results).

| Test | Scenario | Expected behaviour |
|---|---|---|
| T01 | Single service env file | Correct value and origin |
| T02 | Multiple env files | Later definition wins |
| T03 | Inline environment override | Inline definition wins |
| T04 | Project `.env` only | Not automatically injected (see note) |
| T05 | Explicit interpolation | Correct resolved value |
| T06 | Process environment override | Correct precedence |
| T07 | Explicit interpolation env file | Correct input context |
| T08 | Missing variable | Diagnostic |
| T09 | Default expression | Default attributed |
| T10 | Empty vs unset | Distinguished |
| T11 | Required variable missing | Error surfaced |
| T12 | Escaped dollar sign | Not falsely interpolated |
| T13 | Environment list syntax | Correct parsing |
| T14 | Environment map syntax | Correct parsing |
| T15 | Service-only interpolation input | Gap diagnostic |
| T16 | Multiple services | Independent resolution |
| T17 | Missing required env file | Error surfaced |
| T18 | Unsupported construct | Unknown status |
| T19 | Sensitive variable | Masked in UI and export |
| T20 | Native Compose mismatch | No verified status |

Note on T04: a name declared without a value (`environment: [API_KEY]`) does take its value from `.env` or
the process environment. The brief did not mention this case.

**Release gate:** all supported fixture results agree with native Compose, and unsupported constructs produce
explicit diagnostics.

## Out of scope for 0.1.x

- `include`, `extends`, anchors, YAML merge keys, `!reset` and `!override`
- Arbitrary multi-file overlays. The default override file, such as `compose.override.yaml`, **is** supported
- Container runtime inspection, image defaults and `docker compose run -e` overrides
- Remote Docker contexts and remote Compose files
- Secret discovery based on arbitrary value content
- Kubernetes, Terraform and credential rotation
- AI integration, standalone CLI and paid licensing
- Unsaved editor content: only saved files are read, and unsaved changes are flagged

Anything excluded that could affect a result must be surfaced as unsupported.
