plugins {
    alias(libs.plugins.kotlin.jvm)
    alias(libs.plugins.mutation)
}

dependencies {
    testImplementation("org.testng:testng:7.11.0")
}

tasks.test { useTestNG() }
