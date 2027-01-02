# ConfigTrace for Docker Compose

[![Build](https://github.com/pavanraotk/ConfigTrace-for-Docker-Compose/actions/workflows/build.yml/badge.svg?branch=main)](https://github.com/pavanraotk/ConfigTrace-for-Docker-Compose/actions/workflows/build.yml)
[![Latest release](https://img.shields.io/github/v/release/pavanraotk/ConfigTrace-for-Docker-Compose)](https://github.com/pavanraotk/ConfigTrace-for-Docker-Compose/releases/latest)
[![Licence](https://img.shields.io/github/license/pavanraotk/ConfigTrace-for-Docker-Compose)](LICENSE)

An IntelliJ IDEA plugin that shows why each Docker Compose service gets the environment variables it does: where every value comes from, what it overrides, and why a variable can't be used in your Compose file.

> **Install:** needs IntelliJ IDEA 2025.3 or newer. Download the `-signed.zip` file from the [latest release](https://github.com/pavanraotk/ConfigTrace-for-Docker-Compose/releases/latest), then go to **Settings → Plugins → ⚙ → Install Plugin from Disk…**. Open it from **View → Tool Windows → ConfigTrace Compose**. It is not on the JetBrains Marketplace yet.

![ConfigTrace open below a Compose file in IntelliJ IDEA, comparing the api and worker services](docs/images/ide-window.png)

## What it does

### Follow the whole override chain

Select a value to see the declaration that wins and every one it overrides, across `env_file`, `environment` and `compose.override.yaml`. Double-click it to jump to the line.

```text
LOG_LEVEL → api: DEBUG
Value verified by Docker Compose. Sources are ConfigTrace's own analysis
Winner: compose.yaml:8  environment: DEBUG
Overridden: api.env:1  env_file: WARN
Overridden: common.env:1  env_file: INFO
```

![LOG_LEVEL selected for the api service, with the winning value and the two values it overrides](docs/images/tool-window.png)

### Find out why `${...}` can't see a variable

Docker Compose uses environment values in two separate places, which are easy to mix up:

| Used for | Comes from |
|---|---|
| Filling in `${...}` in the Compose file | `.env`, `--env-file` and your shell |
| The container's environment | The service's `env_file` and `environment` |

In this example, `api.env` sets `APP_PORT=9090`, yet the published port is still `8080`:

```yaml
services:
  api:
    env_file:
      - api.env                 # APP_PORT=9090
    ports:
      - "${APP_PORT:-8080}:80"  # 8080:80
```

The container receives `APP_PORT`, but the Compose file never sees it. ConfigTrace points to both lines and explains the gap.

### Compare services

| Variable | api | worker | Status |
|---|---|---|---|
| APP_PORT | 9090 | *Absent* | Different |
| DB_HOST | postgres | *Absent* | Different |
| DB_PASSWORD | •••••• | •••••• | Masked |
| LOG_LEVEL | DEBUG | INFO | Different |

Group variables that share a prefix to keep long lists readable. Each group still counts what it contains:

![Variables starting with DB_ grouped under one heading that counts different, missing and masked variables](docs/images/grouped-view.png)

### Features

- **Checked by Docker Compose:** a value is marked verified only when `docker compose config` agrees. If they disagree, it is shown as unknown. This confirms the value; Compose doesn't report sources, so the lines shown are ConfigTrace's own analysis.
- **Override files:** `compose.override.yaml` is merged as `docker compose up` does. You can turn this off.
- **Your choice of inputs:** use the default `.env` or pick other interpolation files. IntelliJ's own environment variables are left out unless you opt in.
- **Search and filters:** search by name, or show only different, missing or unknown values.
- **Group by prefix:** optionally group variables such as `DB_HOST` and `DB_PASSWORD` under `DB_*`. A closed group still shows how many of its variables are different, missing, unknown, masked or not verified. Grouping goes by name only; Compose does not treat the variables as related.
- **Masked by default:** values with sensitive names, and values built from them, are hidden. You can reveal them, but copied rows stay masked.
- **Copy as Markdown:** paste rows straight into a pull request.

All examples use the synthetic project in [`fixtures/two-service`](fixtures/two-service).

## Principles

- **Read-only.** It never changes your files.
- **Never touches containers.** It never starts, builds or pulls anything. The only Compose commands it runs are `config` and `version`, and only in projects you trust.
- **Local.** No telemetry, and no network requests of its own.
- **Unknown rather than guessed.** Anything it can't work out reliably is reported.

## Limitations

**Not supported yet** (reported in the tool window)

- `include` and `extends`
- YAML merge keys (`<<`), and anchors, aliases or tags in the parts it reads
- Multi-document YAML files
- Compose files beyond the main one and its default override file

**Good to know**

- It reads saved files. Unsaved changes are flagged, not included.
- Services with inactive profiles are shown but not verified.
- Without Docker Compose installed, values are shown but not verified.
- A notice at the top of the tool window states what the analysis does not cover.
- Defaults built into an image, changes made by an entrypoint and `docker compose run -e` are not covered.
- Secrets are detected by variable name, such as `password`, `token` or `api_key`. A secret with an unusual name is not masked.

Compose's rules differ between versions. [Compose semantics](docs/compose-semantics.md) lists what ConfigTrace follows.

## Building

Requires JDK 21, and Docker Compose for the tests that compare results with it.

| Module | Contents |
|---|---|
| `core` | Parsing, interpolation, resolution, masking and reports. No IntelliJ dependencies |
| `compose-adapter` | Runs `docker compose config` and compares the results |
| `intellij-plugin` | The tool window, file selection and source navigation |

```sh
./gradlew test                              # all tests
./gradlew :core:test                        # unit tests only, no Docker needed
./gradlew :intellij-plugin:runIdeExample    # try it in a sandbox IDE with a synthetic project
./gradlew :intellij-plugin:buildPlugin      # ZIP in intellij-plugin/build/distributions
./gradlew :intellij-plugin:verifyPlugin     # run the IntelliJ Plugin Verifier
```

More detail is in the [documentation](docs/README.md).

## Contributing

Issues and pull requests are welcome. Please use made-up values in examples, never real secrets.

## Licence

[Apache License 2.0](LICENSE)

Using Spring Boot too? See [ConfigTrace for Spring Boot](https://github.com/pavanraotk/ConfigTrace-for-Spring-Boot).

*Docker is a trademark of Docker, Inc. ConfigTrace is an independent project, not affiliated with or endorsed by Docker.*
