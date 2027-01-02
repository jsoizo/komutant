pluginManagement {
    repositories {
        maven { url = uri("../../build/repo") }
        gradlePluginPortal()
        mavenCentral()
    }
}

dependencyResolutionManagement {
    versionCatalogs {
        create("libs") {
            from(files("../../gradle/libs.versions.toml"))
        }
    }
}

includeBuild("../../build-logic")

rootProject.name = "testing-frameworks"

include("junit4", "junit5", "kotest", "kotlin-test", "testng")
