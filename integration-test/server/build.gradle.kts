import com.jsoizo.komutant.MutationOperator

plugins {
    alias(libs.plugins.kotlin.jvm)
    alias(libs.plugins.mutation)
}

komutant { excludedOperators.add(MutationOperator.BOOLEAN_RETURN) }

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

val generateIntegrationResource =
    tasks.register("generateIntegrationResource") {
        val directory = layout.buildDirectory.dir("generated/integrationTest")
        outputs.dir(directory)
        doLast {
            directory.get().file("suite.txt").asFile.writeText("integration")
        }
    }

testing.suites.register<JvmTestSuite>("integrationTest") {
    useJUnit("4.13.2")
    dependencies { implementation(project()) }
    sources.resources.srcDir(generateIntegrationResource)
    targets.configureEach {
        testTask.configure {
            filter.includeTestsMatching("integration.server.RequestsIntegrationTest.checksDaysBoundary")
        }
    }
}

providers.gradleProperty("integration.serverTestTask").orNull?.let { task ->
    komutant { testTasks.put("jvm", task) }
}
