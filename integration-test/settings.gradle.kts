pluginManagement {
    repositories {
        maven { url = uri("../build/repo") }
        gradlePluginPortal()
        mavenCentral()
    }
}

buildscript {
    repositories { mavenCentral() }
    dependencies {
        classpath("org.jetbrains.kotlinx:kotlinx-html-jvm:0.7.5")
        classpath("org.jetbrains.kotlinx:kotlinx-serialization-json-jvm:1.6.0")
    }
}

dependencyResolutionManagement {
    versionCatalogs {
        create("libs") {
            from(files("../gradle/libs.versions.toml"))
            providers.gradleProperty("sample.kotlinVersion").orNull?.let { version("kotlin", it) }
        }
    }
}

rootProject.name = "mutation-integration"

include(":shared", ":server", ":other", ":support")

if (providers.gradleProperty("integration.scenario").orNull == "node") include(":node")
