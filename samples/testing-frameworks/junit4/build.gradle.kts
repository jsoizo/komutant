plugins {
    alias(libs.plugins.kotlin.jvm)
    alias(libs.plugins.mutation)
}

dependencies {
    testImplementation("junit:junit:4.13.2")
}

tasks.test { useJUnit() }
