# Feasibility spike

30 December 2026 · Docker Compose v2.34.0-desktop.1 · macOS on Apple silicon · Java 21

> **Historical record.** This describes the spike as it stood on 30 December. Override files, the IntelliJ plugin, the
> trust check, the file-change check and more unit tests have been added since. The decisions below were settled as:
> override files are supported, IntelliJ's environment is opt-in, and rewritten values stay unknown. Compose Config
> Inspector has since been tried: see [competitor findings](competitor-findings.md#hands-on-result).

## Recommendation: GO, with conditions

Line-level provenance can be captured and reconciled with native Compose, and the product is still different enough
to be worth building. The conditions:

1. **Lead with the override chain and the interpolation gap**, not the matrix.
2. **Decide how to handle `compose.override.yaml`** (see [decisions](#decisions-needed)).
3. **Try Compose Config Inspector** before starting the interface. It is the closest competitor and has only been
   reviewed from its listing.

Full implementation has not started and needs approval.

## Fixture result

`fixtures/two-service`, as rendered by the spike:

| Variable | api | worker | Status |
|---|---|---|---|
| APP_PORT | 9090 | Absent | Different |
| DB_HOST | postgres | Absent | Different |
| DB_PASSWORD | •••••• | •••••• | Masked |
| LOG_LEVEL | DEBUG | INFO | Different |

This matches the table in the brief, and every value is verified by native Compose.

| Explanation | Result |
|---|---|
| `LOG_LEVEL` for api | `compose.yaml:8` wins; `api.env:1` and `common.env:1` are overridden |
| `DB_HOST` for api | `compose.yaml:9`, using the value from `.env:1` |
| Port mapping | `8080:80` at `compose.yaml:11`, not `9090:80` |
| Gap diagnostic | `APP_PORT` is defined in `api.env:2` for the container, but is not available to Compose YAML |

## Native commands

| Command | Result |
|---|---|
| `config --format json` | Final values per service. Used for verification |
| `config --environment` | Works, but prints the whole process environment. Not used by the adapter |
| `config --variables` | Works, but loses detail when a name is used more than once. Not used by the adapter |

No containers were started and no images were pulled.

## Acceptance results

All 20 cases pass, plus the two fixture projects and two parser tests: **24 tests, none skipped**. The tests run the
real Docker Compose, and require it when `CI` is set.

- The interface half of T19 is not covered, because there is no interface. The export half is.
- Five deliberate faults, including reversed precedence and a wrong `env_file` lookup order, were each caught.
- One intermittent failure was found: a cancelled check could still verify values if Compose finished within the
  first 50 ms. It was fixed, and the suite then passed 16 times out of 16.

Run them with `./gradlew test`.

## Performance

| Project | `docker compose config`, 5 runs |
|---|---|
| Two services | 0.06 s |
| 30 services, 40 expressions each | 0.09 to 0.10 s |

This is well inside the two-second target. It excludes IDE overhead, which has not been measured.

## Findings that change the brief

- **`.env` can reach a container without an expression**, through a bare name such as `environment: [API_KEY]`.
- **A bare name also removes** a value set by an `env_file`, if nothing else supplies it.
- **Compose errors can print secrets**, so raw error text must never be displayed.
- **Compose rewrites some unquoted values**: `0755` becomes `493`. ConfigTrace shows these as unknown.

See [Compose semantics](compose-semantics.md) for the full list.

## Limitations

- Tested with one Compose version on one operating system. Windows and Linux are untested.
- One Compose file per analysis. Overrides, `include`, `extends`, anchors and merge keys are diagnosed, not resolved.
- Expressions outside `services` are not analysed.
- Services with inactive profiles are shown but not verified.
- Values that depend on `COMPOSE_*` variables, such as `COMPOSE_PROJECT_NAME`, are unknown.
- Files could change between parsing and the native check. The plugin should compare them before and after.
- Masking is by name, so a secret in an ordinary-looking variable is not masked.
- The project trust check is designed but not built.

## Decisions needed

1. **Override files.** Plain `docker compose up` merges `compose.override.yaml`, but 0.1.0 analyses one file and only
   warns. This is a common setup. Recommendation: keep the warning for 0.1.0 and make overrides the first addition.
2. **Process environment.** IntelliJ's environment can differ from your terminal's. Recommendation: exclude it by
   default, offer it as an option, and always show which was used.
3. **Rewritten values.** Recommendation: keep them unknown for 0.1.0, although the native value could be shown.

## Effort

| Phase | Brief | Status |
|---|---|---|
| 0. Feasibility | 2–3 h | Done |
| 1. Core engine | 4–6 h | Mostly done in the spike, for the supported subset |
| 2. Verification and tests | 3–5 h | Mostly done. Remaining: Linux and Windows, more Compose versions, file-change check |
| 3. IntelliJ integration | 4–6 h | Not started; the Spring Boot panel is a strong base |
| 4. Release preparation | 2–4 h | Not started |

The hours are the brief's own planning figures, not new estimates. By those figures, phases 3 and 4 are 6–10 hours, plus the remainder of
phase 2. The least predictable parts are Plugin Verifier results, Marketplace review and checking the interface by hand.
