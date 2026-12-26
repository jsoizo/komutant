# Publish a release

1. Set the version in `gradle/libs.versions.toml`.
2. Publish a GitHub release with that exact tag (e.g. `0.1.0`).

The [release workflow](../.github/workflows/release.yml) runs CI (including macOS Arm64), verifies both local publications, publishes signed compiler plugins to Maven Central, and then publishes the Gradle plugin to the Plugin Portal.

If the Plugin Portal job fails after Maven Central succeeds, rerun the failed job in the same workflow run.

## Secrets

| Environment | Secrets |
| --- | --- |
| `maven-central` | `MAVEN_CENTRAL_USERNAME`, `MAVEN_CENTRAL_PASSWORD`, `SIGNING_IN_MEMORY_KEY`, `SIGNING_IN_MEMORY_KEY_PASSWORD` (if key is passphrase-protected) |
| `gradle-plugin-portal` | `GRADLE_PUBLISH_KEY`, `GRADLE_PUBLISH_SECRET` |

## Check the publications locally

`./gradlew publishLocalPlugins` publishes the Gradle plugin and marker to `build/repo`, and compiler plugins to `build/compiler-repo`. `./gradlew checkSample checkGradleIntegration -Pmutation.targets=jvm` verifies both against the sample and integration tests.
