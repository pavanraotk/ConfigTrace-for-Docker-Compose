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

The `env_file` lookup order is the easiest to get wrong. If `.env` and `a.env` both set `X`, then `${X}` gives
the `.env` value inside `a.env`, but the `a.env` value inside a later `b.env`.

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
- `-f compose.yaml` ignores `compose.override.yaml`, but plain `docker compose up` merges it.
