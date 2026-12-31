# Competitor findings

Listings reviewed on 30 December 2026. Compose Config Inspector tried hands-on on 31 December 2026.

**Method and limits.** Findings come from JetBrains Marketplace listings and its public API, JetBrains
documentation, and the text resources of the Docker plugin bundled with the installed IntelliJ IDEA 2026.3.2.
Only Compose Config Inspector was installed and run. For every other product, claims about missing features mean
"not advertised", not "confirmed absent".

## Summary

| Product | Price | Downloads | Closest overlap | Not advertised |
|---|---|---|---|---|
| [Compose Config Inspector](https://plugins.jetbrains.com/plugin/35243) | Paid | 38 | Effective Compose config, tracing to YAML, source navigation, search | Service matrix, `env_file` provenance, override chain, gap detection, masking |
| [EnvMatrix](https://plugins.jetbrains.com/plugin/36565) | Free | 61 | Matrix, filters, jump to line | Compose precedence: it compares files, not services |
| [EnvLens](https://plugins.jetbrains.com/plugin/37710) | Free, $19 Pro | 29 | Masking; reports Compose variables missing from env files | Per-service results, precedence |
| [EnvContract](https://plugins.jetbrains.com/plugin/36171) | Freemium | 60 | Undefined Compose variables, navigation, matrix by environment | Per-service results, override chain |
| [Stack Doctor](https://plugins.jetbrains.com/plugin/32506) | Free | 211 | Service map, merged preview of two files, missing `env_file` | Environment precedence explanation |
| [ConfigDrift](https://plugins.jetbrains.com/plugin/37646) | Free | 27 | Undefined references | Per-service results |
| [Docker (JetBrains)](https://plugins.jetbrains.com/plugin/7724-docker) | Bundled in Ultimate | 34.9 million | Runs Compose, env files in run configurations, flags unresolved variables | Effective environment per service before running, provenance |

**Compose EnvKit** has been suggested as a command-line alternative, but could not be found on the JetBrains Marketplace,
VS Code Marketplace, GitHub, npm, PyPI or web search, most recently on 1 January 2027. It needs a link before it can be
reviewed.

## The most important competitor was not in the brief

Compose Config Inspector, first released on 18 October 2026, already advertises effective configuration and tracing
back to YAML files. "Trace a Compose value to its source" is therefore not unique. It also supports ordered multiple
files and profiles, which ConfigTrace 0.1.0 excludes.

### Hands-on result

Version 2026.1.0 in IntelliJ IDEA 2026.3.2, using `fixtures/two-service` with no profile or environment file set.

| Selected value | Shown | Origin given |
|---|---|---|
| `api` `LOG_LEVEL` | `DEBUG` | `compose.yaml:8`, marked winner. The overridden `api.env` and `common.env` values are not listed |
| `api` `DB_HOST` | `postgres` | `compose.yaml:9` and its expression. `.env`, which supplied the value, is not mentioned |
| `api` `APP_PORT` | `9090` | "no matching YAML scalar trace"; Open Source is disabled |
| `api` `DB_PASSWORD` | Plain text, in the tree and the details | "no matching YAML scalar trace" |
| `api` published port | `8080` | "no matching YAML scalar trace"; nothing about `APP_PORT` being in `api.env` |
| `worker` `LOG_LEVEL` | `INFO` | "no matching YAML scalar trace" |

Values were correct: it displays the output of `docker compose config --format json`. In this fixture it traced only
values written directly in the Compose YAML. Services appear as separate branches of one tree, with no side-by-side
view seen.

ConfigTrace 0.1.0-SNAPSHOT, in the same IDE with the same fixture:

| Selected value | Shown | Origin given |
|---|---|---|
| `api` `LOG_LEVEL` | `DEBUG` | Winner `compose.yaml:8`; overridden `api.env:1` (`WARN`) and `common.env:1` (`INFO`) |
| `api` `DB_HOST` | `postgres` | Winner `compose.yaml:9`, with `DB_HOST` from `.env:1` |
| `api` `APP_PORT` | `9090` | Winner `api.env:2`, plus a warning that `compose.yaml:11` cannot see it |
| `api` `DB_PASSWORD` | Masked | Winner `common.env:2` |
| `worker` `LOG_LEVEL` | `INFO` | Winner `common.env:1` |

With a `compose.override.yaml` setting `LOG_LEVEL` to `TRACE` for `api`, the two differ in depth:

- **Compose Config Inspector** listed two sources: winner `compose.override.yaml:4` and overridden `compose.yaml:8`. It
  left out the `env_file` values. Its Auto button did not pick up the override, which had to be added by hand.
- **ConfigTrace** merged the override by itself and listed four: the same two, then `api.env:1` and `common.env:1`.

So an override chain between Compose files is not unique to ConfigTrace. A chain that includes `env_file` is.

ConfigTrace covers environment variables only. It does not show the resolved port or the rest of the configuration, and
does not support profiles.

Not tested in Compose Config Inspector: profiles, an explicit environment file, search, and what the copy buttons
put on the clipboard.

## Is ConfigTrace materially different?

Yes. No reviewed listing advertises this combination, and Compose Config Inspector did not show items 1, 2, 3 or 5 when
tried:

1. Services side by side in one matrix
2. The full winner and overridden chain across `env_file` **and** `environment`, with line numbers
3. An explanation when a variable exists for the container but not for Compose YAML
4. Values marked verified only when native Compose agrees
5. Masking by default, free and open source

Items 2 and 3 are the strongest. A matrix or masking alone is not a differentiator.

## Demand is unproven

The specialised plugins have between 27 and 211 downloads, though several are only weeks old. This suggests either a
young niche or limited demand. Test it with a small first release rather than a larger scope.
