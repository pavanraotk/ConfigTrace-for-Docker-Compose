plugins {
    `java-library`
}

java {
    toolchain {
        languageVersion = JavaLanguageVersion.of(21)
    }
}

repositories {
    mavenCentral()
}

dependencies {
    api(project(":core"))
    // JSON is a YAML subset, so Compose's JSON output needs no extra parser dependency.
    implementation(libs.snakeyaml.engine)

    testImplementation(platform(libs.junit.bom))
    testImplementation(libs.junit.jupiter)
    testRuntimeOnly(libs.junit.platform.launcher)
}

tasks.test {
    useJUnitPlatform()
    val fixtures = rootProject.layout.projectDirectory.dir("fixtures")
    systemProperty("configtrace.fixtures", fixtures.asFile.absolutePath)
    inputs.dir(fixtures)
    // The result depends on the installed Docker Compose, which Gradle cannot see.
    outputs.upToDateWhen { false }
    outputs.cacheIf { false }
    testLogging {
        events("passed", "skipped", "failed")
    }
}
