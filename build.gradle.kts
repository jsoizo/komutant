import groovy.json.JsonSlurper
import org.gradle.plugin.compatibility.compatibility

plugins {
    alias(libs.plugins.kotlin.jvm)
    alias(libs.plugins.kotlin.serialization)
    id("com.gradle.plugin-publish") version "2.2.1"
    id("com.gradleup.shadow") version "9.6.1"
}

group = "com.jsoizo"
version = libs.versions.mutation.get()
val isSnapshot = version.toString().endsWith("-SNAPSHOT")

repositories { mavenCentral() }

java {
    sourceCompatibility = JavaVersion.VERSION_17
    targetCompatibility = JavaVersion.VERSION_17
}
kotlin.compilerOptions.jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17)

gradlePlugin {
    website = "https://github.com/jsoizo/komutant"
    vcsUrl = "https://github.com/jsoizo/komutant"
    plugins {
        create("kotlinMutation") {
            id = libs.plugins.mutation.get().pluginId
            implementationClass = "com.jsoizo.komutant.MutationPlugin"
            tags.set(listOf("kotlin", "multiplatform", "mutation-testing"))
            displayName = "Komutant"
            description = "Run mutation testing for Kotlin Multiplatform and Kotlin/JVM projects on JVM, Android host tests, Kotlin/JS on Node.js, Linux x86-64, Windows x64, macOS Arm64, and iOS, tvOS, and watchOS simulators."
            compatibility {
                features {
                    configurationCache = false
                    isolatedProjects = false
                }
            }
        }
    }
}

publishing {
    publications.withType<MavenPublication>().configureEach {
        pom {
            name.set("Komutant")
            description.set("Gradle plugin for mutation testing Kotlin Multiplatform and Kotlin/JVM projects.")
            url.set("https://github.com/jsoizo/komutant")
            licenses {
                license {
                    name.set("MIT License")
                    url.set("https://opensource.org/license/mit")
                }
            }
            developers {
                developer {
                    id.set("jsoizo")
                    name.set("Jun Sekine")
                    url.set("https://github.com/jsoizo")
                }
            }
            scm {
                url.set("https://github.com/jsoizo/komutant")
                connection.set("scm:git:https://github.com/jsoizo/komutant.git")
                developerConnection.set("scm:git:ssh://git@github.com/jsoizo/komutant.git")
            }
        }
    }

    repositories {
        if (isSnapshot) {
            // The Gradle Plugin Portal does not accept SNAPSHOT versions
            maven {
                name = "mavenCentral"
                url = uri("https://central.sonatype.com/repository/maven-snapshots/")
                credentials(PasswordCredentials::class)
            }
        }
        maven {
            name = "sample"
            url = uri(layout.buildDirectory.dir("repo"))
        }
    }
}

if (isSnapshot) {
    val publishPlugin = "publishPluginMavenPublicationToMavenCentralRepository"
    val publishMarker = "publishKotlinMutationPluginMarkerMavenPublicationToMavenCentralRepository"
    tasks.matching { it.name == publishPlugin || it.name == publishMarker }.configureEach {
        mustRunAfter(":compiler:publishToMavenCentral")
    }
    tasks.matching { it.name == publishMarker }.configureEach {
        mustRunAfter(publishPlugin)
    }
    tasks.register("publishToMavenCentral") {
        group = "publishing"
        description = "Publish the plugin snapshot to Maven Central."
        dependsOn("publishAllPublicationsToMavenCentralRepository")
    }
}

val bundled = configurations.create("bundled") {
    isTransitive = false
    isCanBeConsumed = false
    attributes.attribute(Usage.USAGE_ATTRIBUTE, objects.named(Usage.JAVA_RUNTIME))
}
configurations.compileOnly { extendsFrom(bundled) }
configurations.testImplementation { extendsFrom(bundled) }
// Shadow publishes only the dependencies of its own configuration by default
configurations.shadowRuntimeElements { extendsFrom(configurations.implementation.get()) }

dependencies {
    bundled(project(":contract"))
    bundled(libs.kotlinx.html)
    compileOnly(gradleKotlinDsl())
    compileOnly(libs.kotlin.gradle.plugin)
    implementation(libs.kotlinx.serialization.json)
    implementation(libs.jna.platform)
    testImplementation(libs.kotlin.gradle.plugin)
    testImplementation(libs.kotlin.test)
    testImplementation(libs.junit.api)
    testImplementation(libs.json.schema.validator)
    testRuntimeOnly(libs.junit.engine)
    testRuntimeOnly(libs.junit.launcher)
}

tasks.shadowJar {
    archiveClassifier.set("")
    configurations.set(listOf(bundled))
    from("LICENSE") { into("META-INF") }
    // Gradle would mix the classes with those of another version that a plugin of the user's build brings
    relocate("kotlinx.html", "com.jsoizo.komutant.shaded.html")
    minimize()
}
java.withSourcesJar()
tasks.named<Jar>("sourcesJar") { from(project(":contract").file("src/main/kotlin")) }
tasks.test {
    useJUnitPlatform()
    inputs.dir("schemas").withPathSensitivity(PathSensitivity.RELATIVE)
}

tasks.processResources {
    val metadata = mapOf(
        "group" to project.group.toString(),
        "version" to project.version.toString(),
        "kotlinLines" to listOf(libs.versions.kotlin23, libs.versions.kotlin24, libs.versions.kotlin)
            .joinToString(",") { it.get().substringBeforeLast('.') },
    )
    inputs.properties(metadata)
    filesMatching("com/jsoizo/komutant/compiler.properties") { expand(metadata) }
}

tasks.register("publishLocalPlugins") {
    group = "publishing"
    description = "Publish the Gradle and compiler plugins to separate local Maven repositories."
    dependsOn("publishAllPublicationsToSampleRepository", ":compiler:publishAllPublicationsToCompilerRepository")
}

fun registerSample(directory: String, name: String, runTask: String, checkTask: String) {
    tasks.register<Exec>(runTask) {
        group = "verification"
        description = "Publish both plugins locally and run the $name sample."
        dependsOn("publishLocalPlugins")
        val launcher = if (System.getProperty("os.name").startsWith("Windows")) "gradle.bat" else "gradle"
        commandLine(gradle.gradleHomeDir!!.resolve("bin/$launcher"), "-p", directory, "testMutant")
        if (gradle.startParameter.isOffline) args("--offline")
        listOf(
            "komutant.targets", "komutant.baselineTimeoutSeconds", "komutant.timeoutSeconds", "komutant.failFast", "komutant.diffBase",
            "sample.kotlinVersion", "sample.agpVersion",
        ).forEach { key ->
            providers.gradleProperty(key).orNull?.let { args("-P$key=$it") }
        }
    }

    tasks.register(checkTask) {
        group = "verification"
        description = "Run the $name sample and compare its mutation results with $directory/expected-results.txt."
        dependsOn(runTask)
        val expectedFile = file("$directory/expected-results.txt")
        val reportFile = file("$directory/build/komutant/report.json")
        val requested = providers.gradleProperty("komutant.targets").orNull?.split(',')?.map(String::trim)
        doLast {
            val results = (JsonSlurper().parse(reportFile) as Map<*, *>)["targets"] as Map<*, *>
            val actual = results.flatMap { (target, result) ->
                ((result as Map<*, *>)["mutants"] as List<*>).map { mutant ->
                    val fields = mutant as Map<*, *>
                    val change = "${fields["original"]} → ${fields["replacement"]}".replace("\n", "\\n")
                    "$target ${fields["file"]}:${fields["line"]}:${fields["column"]} ${fields["status"]} $change"
                }
            }.sorted()
            val targets = requested ?: results.keys
            val expected = expectedFile.readLines().filter { it.substringBefore(' ') in targets }.sorted()
            if (actual.isEmpty() || actual != expected) {
                throw GradleException(
                    (listOf("Sample results differ from $expectedFile", "Expected:") + expected + "Actual:" + actual)
                        .joinToString("\n")
                )
            }
        }
    }
}

registerSample("samples/kmp", "KMP", runTask = "testMutant", checkTask = "checkSample")
registerSample("samples/android", "Android", runTask = "testMutantAndroid", checkTask = "checkAndroidSample")
registerSample("samples/ios", "Apple simulator", runTask = "testMutantIos", checkTask = "checkIosSample")

apply(from = "gradle/check-integration.gradle.kts")
