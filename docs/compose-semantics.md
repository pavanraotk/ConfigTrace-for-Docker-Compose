# Observed Docker Compose semantics

Everything here was observed with **Docker Compose v2.34.0-desktop.1 on macOS**, using synthetic files and a
cleared process environment. Other versions may differ, which is why every result is checked natively.

## Two separate layers

1. **Interpolation inputs** supply values to `${...}` in Compose YAML: the process environment first, then
   `--env-file` files (last wins). `.env` in the project directory is used only if no `--env-file` is given.
2. **Service environment** is what the container receives: `env_file` entries (last wins), then `environment`.

A value crosses from layer 1 to layer 2 only through an expression or a bare variable name.

## Rules the engine depends on

| Situation | Observed result |
|---|---|
| `environment: [KEY]` or `KEY:` with no value | Taken from the interpolation inputs; otherwise `null` (unset) |
| `KEY:` with no value, also set in an `env_file` | The `env_file` value is **removed** |
| Bare `KEY` line in an `env_file` | Taken from the interpolation inputs; otherwise ignored |
| `${X}` inside a service `env_file` | Looked up in **earlier env_files**, then the interpolation inputs, then earlier lines of the same file |
| `${X}` inside `.env` | Process environment, then earlier `--env-file` files, then earlier lines |
| `- ${NAME}_X=v` in list form | The name is interpolated too; in map form, keys are not |
| `$1`, `a$ b`, trailing `$` | Kept literally |
| Single-quoted env-file value | Not interpolated |
| Duplicate map key | Error; in list form the last entry wins |
| Service with an inactive profile | Missing from the output |
| Same `env_file` path listed twice | Loaded once: first position, last options. `a.env` and `./a.env` count as different |

The `env_file` lookup order is the easiest to get wrong. If `.env` and `a.env` both set `X`, then `${X}` gives
the `.env` value inside `a.env`, but the `a.env` value inside a later `b.env`.

## Override files

Without `-f`, Compose uses the first of `compose.yaml`, `compose.yml`, `docker-compose.yml`, `docker-compose.yaml`,
and merges the first of `compose.override.yml`, `compose.override.yaml`, `docker-compose.override.yml`,
`docker-compose.override.yaml`. The two names do not need to match.

| Situation | Observed result |
|---|---|
| `environment` in both files | Merged by variable name, in any mix of map and list forms |
| Name without a value in the override | Replaces the base value with the interpolation input, or unsets it |
| `env_file` in both files | Appended, so the override's file wins, but `environment` in either file still outranks it |
| Relative paths in the override | Start from the first file's folder |
| Empty override, service or `environment` | Changes nothing |
| `${X:?}` in the base, replaced by the override | Still an error |

## Unquoted YAML values may be rewritten

| Written | Container receives |
|---|---|
| `1.50` | `1.5` |
| `0755` | `493` |
| `0x1F` | `31` |
| `1_000` | `1000` |
| `1e3` | `1000` |
| `2024-01-01` | `2024-01-01 00:00:00 +0000 UTC` |
| `yes`, `on`, `1:30` | unchanged |

The engine reports these rewritten forms as unknown and suggests quoting them.

## Reading native output safely

- `config --format json` doubles every literal `$`, because its output is itself a Compose file.
- `config --environment` prints the **whole process environment**, including unrelated secrets. The spike ran it
  by hand; the adapter never does.
- `config --variables` lists variables and defaults, but shows one row per name even when expressions differ.
  It is not a reliable source for explanations.
- Error output can contain secrets. An unterminated quote produces
  `unterminated quoted value "<the value>`. Raw stderr must never be shown or logged.
- `-f compose.yaml` on its own ignores `compose.override.yaml`, but plain `docker compose up` merges it.
