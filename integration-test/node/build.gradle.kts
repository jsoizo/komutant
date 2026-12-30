import com.jsoizo.komutant.MutationOperator
import org.jetbrains.kotlin.gradle.targets.js.testing.KotlinJsTest

plugins {
    alias(libs.plugins.kotlin.multiplatform)
    alias(libs.plugins.mutation)
}

repositories {
    exclusiveContent {
        forRepository { maven { url = uri(rootDir.resolve("../build/compiler-repo")) } }
        filter { includeGroup("com.jsoizo") }
    }
    mavenCentral()
}

kotlin {
    js { nodejs() }
    sourceSets.commonTest.dependencies { implementation(kotlin("test")) }
}

tasks.withType<KotlinJsTest>().configureEach {
    ignoreRunFailures = true
}

komutant { includedOperators.add(MutationOperator.BOUNDARY) }
