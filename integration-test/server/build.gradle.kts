plugins {
    alias(libs.plugins.kotlin.jvm)
    alias(libs.plugins.mutation)
}

repositories {
    exclusiveContent {
        forRepository { maven { url = uri(rootDir.resolve("../build/compiler-repo")) } }
        filter { includeModuleByRegex("""com\.jsoizo""", "komutant-compiler-.*") }
    }
    mavenCentral()
}

dependencies {
    testImplementation(libs.kotlin.test)
    testRuntimeOnly(libs.junit.engine)
    testRuntimeOnly(libs.junit.launcher)
}

tasks.test { useJUnitPlatform() }

if (providers.gradleProperty("integration.scenario").orNull == "jvm-test-tasks") {
    val integrationTest = sourceSets.create("integrationTest") {
        compileClasspath += sourceSets.main.get().output
        runtimeClasspath += sourceSets.main.get().output
    }
    configurations.named(integrationTest.implementationConfigurationName) { extendsFrom(configurations.testImplementation.get()) }
    configurations.named(integrationTest.runtimeOnlyConfigurationName) { extendsFrom(configurations.testRuntimeOnly.get()) }
    tasks.register<Test>("integrationTest") {
        testClassesDirs = integrationTest.output.classesDirs
        classpath = integrationTest.runtimeClasspath
        useJUnitPlatform()
        filter { excludeTestsMatching("*.needsAnotherServer") }
        dependsOn(tasks.test)
    }
    komutant { jvmTestTasks.put("jvm", "integrationTest") }
}
