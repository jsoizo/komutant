import com.jsoizo.komutant.MutationOperator
import com.jsoizo.komutant.MutationPlatform

plugins {
    alias(libs.plugins.kotlin.multiplatform)
    alias(libs.plugins.kotlin.serialization) apply false
    alias(libs.plugins.mutation)
    alias(libs.plugins.kover) apply false
}

repositories {
    exclusiveContent {
        forRepository { maven { url = uri(rootDir.resolve("../build/compiler-repo")) } }
        filter { includeModuleByRegex("""com\.jsoizo""", "komutant-compiler-.*") }
    }
    mavenCentral()
}

val scenario = providers.gradleProperty("integration.scenario").get()
val jvmTarget = if (scenario == "named-test-task") "desktop" else "jvm"

if (scenario == "kover") apply(plugin = "org.jetbrains.kotlinx.kover")

val serialization = scenario in setOf("serialization", "selected-tests-and-operators", "file-patterns")

if (serialization) apply(plugin = "org.jetbrains.kotlin.plugin.serialization")

if (scenario in setOf("statuses", "cross-target")) komutant { platforms.add(MutationPlatform.JVM) }

if (scenario == "platform-options")
    komutant {
        platforms.set(
            providers.gradleProperty("integration.platforms").map { value ->
                value.split(',').map(MutationPlatform::valueOf)
            },
        )
    }

if (scenario == "selected-tests-and-operators") {
    komutant {
        excludedTests.add("integration.LimitsTest.checksBoundary")
        includedOperators.add(MutationOperator.BOUNDARY)
    }
}

if (scenario == "select-relevant-tests") komutant { selectRelevantTests = true }

if (scenario == "boolean-return") komutant { includedOperators.add(MutationOperator.BOOLEAN_RETURN) }
else if (scenario != "excluded-operators") komutant { excludedOperators.add(MutationOperator.BOOLEAN_RETURN) }

if (scenario == "excluded-operators") komutant { excludedOperators.set(MutationOperator.entries) }

if (scenario == "file-patterns") {
    komutant {
        val sourcePattern =
            if (providers.gradleProperty("komutant.targets").orNull == "jvm") "**/kotlin/**" else "**/generated/**"
        include(sourcePattern, "**/missing/**")
        exclude("**/serialization/**")
    }
}

if (scenario.startsWith("fail-fast")) komutant { failFast = true }

if (scenario in setOf("fail-on-survivors-disabled", "fail-on-survivors-overridden"))
    komutant { failOnSurvivors = false }

if (scenario == "fixed-output") {
    tasks
        .withType<org.jetbrains.kotlin.gradle.tasks.KotlinCompile>()
        .named { it == "compileKotlinJvm" }
        .configureEach {
            destinationDirectory.set(file("build/fixed-classes"))
        }
}

if (scenario == "dependent-module") {
    tasks
        .withType<org.jetbrains.kotlin.gradle.tasks.KotlinCompile>()
        .named { it == "compileKotlinJvm" }
        .configureEach {
            val stamp = file("build/compiled.txt")
            outputs.file(stamp)
            doLast { stamp.writeText("compiled") }
        }
}

val generateSource =
    tasks.register("generateSource") {
        val directory = layout.buildDirectory.dir("generated/fixture")
        outputs.dir(directory)
        doLast {
            directory.get().file("Generated.kt").asFile.writeText("fun isGenerated(value: Int): Boolean = value < 20\n")
        }
    }

kotlin {
    jvm(jvmTarget) {
        if (scenario == "named-test-task") {
            val main = compilations.getByName("main")
            val integrationTest =
                compilations.create("integrationTest") {
                    associateWith(main)
                    defaultSourceSet.dependencies {
                        implementation(libs.kotlin.test)
                        runtimeOnly(libs.junit.engine)
                        runtimeOnly(libs.junit.launcher)
                    }
                }
            testRuns.create("integration") {
                setExecutionSourceFrom(integrationTest)
                executionTask.configure { useJUnitPlatform() }
            }
        }
    }
    if (scenario == "cross-target") macosArm64()

    sourceSets {
        commonMain { kotlin.srcDir(generateSource) }
        if (scenario == "compile-error") jvmMain { kotlin.srcDir("src/broken/kotlin") }
        if (scenario == "dependent-module") {
            jvmMain { kotlin.srcDir("src/dependentModule/kotlin") }
            jvmTest {
                kotlin.srcDir("src/dependentModuleTest/kotlin")
                dependencies { implementation(project(":support")) }
            }
        }
        if (scenario == "select-relevant-tests") {
            // Main code can depend on another compilation, which is compiled without the runtime.
            val api = jvm().compilations.create("api")
            jvmMain { dependencies { implementation(api.output.allOutputs) } }
            jvmTest { kotlin.srcDir("src/selectionTest/kotlin") }
        }
        if (serialization) {
            jvmMain {
                kotlin.srcDir("src/serialization/kotlin")
                dependencies { implementation(libs.kotlinx.serialization.json) }
            }
            jvmTest { kotlin.srcDir("src/serializationTest/kotlin") }
        }
        named("${jvmTarget}Test") {
            if (scenario == "named-test-task") kotlin.srcDir("src/jvmTest/kotlin")
            dependencies {
                implementation(libs.kotlin.test)
                if (scenario != "junit4") {
                    runtimeOnly(libs.junit.engine)
                    runtimeOnly(libs.junit.launcher)
                }
            }
        }
    }
}

providers.gradleProperty("integration.desktopTestTask").orNull?.let { task ->
    komutant { testTasks.put("desktop", task) }
}

tasks.named<Test>("${jvmTarget}Test") {
    if (scenario == "junit4") useJUnit() else useJUnitPlatform()
    systemProperty("integration.scenario", scenario)
    systemProperty("integration.projectValue", providers.gradleProperty("integration.projectValue").get())
    systemProperty("integration.systemValue", providers.systemProperty("integration.systemValue").get())
    when (scenario) {
        "junit4" ->
            doFirst {
                check(systemProperties.put("fixture.started", "true") == null) { "Reused test task" }
            }
        "fail-fast-overridden" -> failFast = true
        "failing-finalizer" -> finalizedBy("cleanupFixture")
        "reset-environment" -> doFirst { setEnvironment(System.getenv()) }
        "kover" ->
            doFirst {
                check(allJvmArgs.none { it.startsWith("-javaagent:") && "kover" in it }) {
                    "Kover would lock its result file"
                }
            }
        "post-test-failure" -> {
            val baselineCompleted = layout.projectDirectory.file("build/komutant/post-test-baseline").asFile
            val postTestRun = providers.gradleProperty("integration.postTestRun").get()
            doLast {
                check(baselineCompleted.createNewFile()) { "Fixture post-test action failed ($postTestRun)" }
            }
        }
        "endless-output" -> testLogging.showStandardStreams = true
        "daemon-crash" -> doFirst { if (environment["KOMUTANT_ID"] == "1") Runtime.getRuntime().halt(1) }
        "cross-target" -> dependsOn("compileKotlinMacosArm64")
    }
}

tasks.register("cleanupFixture") {
    doLast { error("Fixture cleanup failed") }
}
