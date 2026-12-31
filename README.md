# ConfigTrace-for-Docker-Compose
An IntelliJ IDEA plugin for tracing Docker Compose environment variables, configuration precedence and overrides across services.

**Status:** feasibility spike. The analysis engine works and is checked against native Docker Compose; the IntelliJ plugin is not built yet.
See the [spike results](docs/feasibility-spike.md) and the [documentation](docs/README.md).

## Development

Requires Java 21 and Docker Compose. Tests run only `docker compose config`, so no containers are started.

```shell
./gradlew test
```
