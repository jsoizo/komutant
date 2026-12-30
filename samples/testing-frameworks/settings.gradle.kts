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

rootProject.name = "testing-frameworks"
include("junit4", "junit5", "kotest", "kotlin-test", "testng")
