pluginManagement {
    repositories {
        maven { url = uri("../build/repo") }
        gradlePluginPortal()
        mavenCentral()
    }
}

// An old version for every project, as if another plugin of the build used it
buildscript {
    repositories { mavenCentral() }
    dependencies { classpath("org.jetbrains.kotlinx:kotlinx-html-jvm:0.7.5") }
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
include(":shared", ":server", ":other")
