# Architecture

## Modules

| Module | Responsibility | Status |
|---|---|---|
| `core` | Parsing, interpolation, resolution, provenance, masking and reports. No IntelliJ APIs, file access or processes | Spike |
| `compose-adapter` | Runs native Compose and reconciles its result | Spike |
| `intellij-plugin` | File selection, tool window, navigation and presentation | After approval |
| `fixtures` | Synthetic Compose projects | Spike |

Resolution is separate from ConfigTrace for Spring Boot. Common code is not extracted into a shared library until
both products are stable.

## Flow

```text
ResolutionContext (Compose file, env files, process environment)
   ├─► EnvironmentResolver ──► Analysis: values, declarations, lines, diagnostics
   └─► ComposeCli ───────────► NativeResult: values only
                                   │
              NativeVerifier ◄─────┘
                   └─► Analysis with each value verified, or withdrawn as unknown
```

Native Compose reports final values but not where they came from. The core supplies the explanation, and Compose
confirms it. Both receive the same context, so they answer the same question.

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
- Masking is by variable name, and extends to values built from a sensitive variable, such as a database URL.

The plugin must also refuse to run Compose in untrusted projects. The core cannot know this, so it belongs to
`intellij-plugin`.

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

The new plugin needs its own plugin ID and tool window ID: the Spring plugin already uses
`io.github.pavanraotk.configtrace` and `ConfigTrace`, and users may install both.
