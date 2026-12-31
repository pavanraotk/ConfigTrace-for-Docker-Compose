# Competitor findings

Reviewed on 30 December 2026.

**Method and limits.** Findings come from JetBrains Marketplace listings and its public API, JetBrains
documentation, and the text resources of the Docker plugin bundled with the installed IntelliJ IDEA 2026.3.2.
**No competitor was installed or run**, so claims about missing features mean "not advertised", not "confirmed absent".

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

**Compose EnvKit** could not be found on the JetBrains Marketplace, VS Code Marketplace, GitHub or web search. If you
have a link, it still needs reviewing.

## The most important competitor was not in the brief

Compose Config Inspector, first released on 18 October 2026, already advertises effective configuration and tracing
back to YAML files. "Trace a Compose value to its source" is therefore not unique. It also supports ordered multiple
files and profiles, which ConfigTrace 0.1.0 excludes.

## Is ConfigTrace materially different?

Yes, narrowly. No reviewed listing advertises this combination:

1. Services side by side in one matrix
2. The full winner and overridden chain across `env_file` **and** `environment`, with line numbers
3. An explanation when a variable exists for the container but not for Compose YAML
4. Values marked verified only when native Compose agrees
5. Masking by default, free and open source

Items 2 and 3 are the strongest. A matrix or masking alone is not a differentiator.

## Demand is unproven

The specialised plugins have between 27 and 211 downloads, though several are only weeks old. This suggests either a
young niche or limited demand. Test it with a small first release rather than a larger scope.
