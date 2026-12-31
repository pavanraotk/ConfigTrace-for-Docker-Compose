# ConfigTrace-for-Docker-Compose
An IntelliJ IDEA plugin for tracing Docker Compose environment variables, configuration precedence and overrides across services.

![ConfigTrace comparing two services, with the password masked and a warning that APP_PORT is not available to Compose YAML](docs/images/tool-window.png)

- Compare every service's environment in one table
- See the winning declaration and everything it overrides, with file and line
- Find out why a variable reaches a container but not `${...}` in your Compose file
- Values are marked verified only when `docker compose config` agrees

It is read-only, runs locally, and never starts, builds or pulls containers. **Not released yet.**
See the [documentation](docs/README.md).

## Development

Requires Java 21 and Docker Compose.

```shell
./gradlew test                              # all tests
./gradlew :core:test                        # unit tests only, no Docker needed
./gradlew :intellij-plugin:runIdeExample    # try it in a sandbox IDE
./gradlew :intellij-plugin:buildPlugin      # ZIP in intellij-plugin/build/distributions
```
