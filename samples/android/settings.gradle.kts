pluginManagement {
    repositories {
        maven { url = uri("../../build/repo") }
        google()
        gradlePluginPortal()
        mavenCentral()
    }
}

dependencyResolutionManagement {
    repositories {
        exclusiveContent {
            forRepository { maven { url = uri(rootDir.resolve("../../build/compiler-repo")) } }
            filter { includeModuleByRegex("""com\.jsoizo""", "komutant-compiler-.*") }
        }
        google()
        mavenCentral()
    }

    versionCatalogs {
        create("libs") {
            from(files("../../gradle/libs.versions.toml"))
            providers.gradleProperty("sample.kotlinVersion").orNull?.let { version("kotlin", it) }
            providers.gradleProperty("sample.agpVersion").orNull?.let { version("agp", it) }
        }
    }
}

rootProject.name = "sample-android"

if (providers.gradleProperty("sample.androidFirst").isPresent) {
    rootProject.buildFileName = "android-first.gradle.kts"
}
