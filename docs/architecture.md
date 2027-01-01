# Architecture

## Modules

| Module | Responsibility | Status |
|---|---|---|
| `core` | Parsing, interpolation, resolution, provenance, masking and reports. No IntelliJ APIs, file access or processes | Built |
| `compose-adapter` | Runs native Compose and reconciles its result | Built |
| `intellij-plugin` | File selection, tool window, navigation and presentation | Built |
| `fixtures` | Synthetic Compose projects | Built |

Resolution is separate from ConfigTrace for Spring Boot. Common code is not extracted into a shared library until
both products are stable.

## Flow

```text
ResolutionContext (Compose files, env files, process environment)
   ├─► EnvironmentResolver ──► Analysis: values, declarations, lines, diagnostics
   └─► ComposeCli ───────────► NativeResult: values only
                                   │
              NativeVerifier ◄─────┘
                   └─► Analysis with each value verified, or withdrawn as unknown
```

Native Compose reports final values but not where they came from. The core supplies the explanation, and Compose
confirms the value. Both receive the same context, so they answer the same question.

**Verified covers the final value only.** Compose doesn't report sources, so the winning line and the overridden ones are
ConfigTrace's own analysis. The acceptance tests check them against known fixtures.

## Data model

- `ResolvedVariable`: final state and value, the winning `Declaration`, overridden declarations, verified flag
- `Declaration`: layer (`ENV_FILE` or `ENVIRONMENT`), source line, state, and the `Reference`s used to build it
- `Reference`: an interpolation lookup, with its outcome (resolved, defaulted, alternate, missing, required) and source
- `InterpolatedField`: any other service field containing an expression, such as a port

This keeps interpolation (`Reference`) separate from injection (`Declaration`). States are `VALUE`, `EMPTY`,
`UNSET` and `UNKNOWN`. Absent means there is no declaration. Defaulted is a property of the declaration, because a
defaulted value can also be empty.

## Unknown rather than guessed

- Unsupported `environment` content makes all of that service's variables unknown.
- An unreadable `env_file` makes values won by an `env_file` unknown; inline values stand.
- An unreadable interpolation file makes lookups that depend on it unknown, not missing.
- If Compose disagrees, the value is withdrawn but its source lines remain available.
- If Compose fails or is unavailable, declarations are still shown, with nothing marked verified.

## Security

- Arguments are passed as a list, never through a shell. The docker path must be absolute.
- The child process receives only the variables in the context. `COMPOSE_*` settings are removed, because they can
  change which files and profiles are used.
- Only `docker compose config --format json` is run, with a timeout, cancellation and an output limit.
- Files using `include` or `extends` are never passed to the CLI, as these can load other files.
- Compose error text is mapped to fixed descriptions, never repeated.
- Model types that hold values omit them from `toString()`.
- Masking is by variable name, and extends to values built from a sensitive variable, such as a database URL. It follows
  the value through any number of other variables. A shell variable built from a secret outside these files can't be
  recognised unless its own name is sensitive.

- The plugin does not run Compose in untrusted projects. Files are still parsed and shown, unverified.
- If any file changes between parsing and the native check, nothing is marked verified.
- Search matches names only, and copied rows are masked even while values are revealed.
- Saved settings hold only the chosen file path and three switches, never values.
- Grouping is display only. `VariableGroup` in `core` splits finished matrix rows by name, and the table model adds heading
  rows. A heading never reveals values, and copying it copies its matching variables, masked.

## Process environment

By default only the variables docker needs to start are used, such as `PATH`, `HOME` and `DOCKER_CONFIG`. They stay
visible to expressions like `${HOME}`, because Compose sees them too. **Use IntelliJ's Environment Variables** adds the
rest, per project. The tool window always shows which inputs were used, as IntelliJ's variables can differ from a
terminal's.

## Reuse from ConfigTrace for Spring Boot

Reviewed at commit `cceceba`. That repository was not modified.

| Component | Finding |
|---|---|
| Gradle build and wrapper | Reused, with the IntelliJ parts removed for now |
| YAML parsing approach | Same library and node-tree technique; different traversal |
| Sensitive key detection | Pattern list adapted; reference-based masking is new |
| Diagnostics | Same shape, with new codes |
| `ConfigTracePanel`, table model, renderer | Good starting point: background task, filters, navigation, copy and reveal are all present. Needs service columns and an explanation pane |
| GitHub Actions build and release | Reusable after renaming the artifact. CI must run where Docker Compose is installed |
| Configuration resolution | Not reusable |

The plugin ID is `io.github.pavanraotk.configtrace.compose` and the tool window is **ConfigTrace Compose**, so it can be
installed alongside the Spring Boot plugin.
