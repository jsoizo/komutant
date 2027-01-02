plugins {
    `embedded-kotlin`
    kotlin("plugin.serialization") version embeddedKotlinVersion
}

group = "com.jsoizo.build"

repositories { mavenCentral() }

java {
    sourceCompatibility = JavaVersion.VERSION_17
    targetCompatibility = JavaVersion.VERSION_17
}

kotlin.compilerOptions.jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17)

dependencies { implementation(libs.kotlinx.serialization.json) }
