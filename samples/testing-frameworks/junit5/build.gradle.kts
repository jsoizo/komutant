plugins {
    alias(libs.plugins.kotlin.jvm)
    alias(libs.plugins.mutation)
}

dependencies {
    testImplementation("org.junit.jupiter:junit-jupiter:5.13.4")
    testRuntimeOnly("org.junit.platform:junit-platform-launcher:1.13.4")
}

tasks.test { useJUnitPlatform() }
