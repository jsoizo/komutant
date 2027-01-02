package com.jsoizo.komutant.result

import com.jsoizo.komutant.MutationExtension
import java.io.File
import java.io.IOException
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import org.gradle.api.tasks.testing.TestDescriptor
import org.gradle.api.tasks.testing.TestListener
import org.gradle.api.tasks.testing.TestResult

/** [test] is a pattern for [MutationExtension.excludedTests]. */
@Serializable internal data class TestTime(val test: String, val milliseconds: Long)

internal fun List<TestTime>.slowestFirst(): List<TestTime> =
    sortedWith(compareByDescending(TestTime::milliseconds).thenBy(TestTime::test))

internal fun readTestTimes(file: File): List<TestTime> =
    try {
        Json.decodeFromString(file.readText())
    } catch (_: IOException) {
        emptyList()
    } catch (_: SerializationException) {
        emptyList()
    }

internal class TestTimeRecorder(private val file: File) : TestListener {
    private val times = mutableMapOf<String, Long>()

    override fun beforeSuite(suite: TestDescriptor) = Unit

    override fun beforeTest(testDescriptor: TestDescriptor) = Unit

    override fun afterTest(testDescriptor: TestDescriptor, result: TestResult) {
        if (result.resultType == TestResult.ResultType.SKIPPED) return
        val pattern = testDescriptor.exclusionPattern() ?: return
        times.merge(pattern, result.endTime - result.startTime, Long::plus)
    }

    override fun afterSuite(suite: TestDescriptor, result: TestResult) {
        if (suite.parent != null) return
        try {
            file.parentFile.mkdirs()
            file.writeText(Json.encodeToString(times.map { (test, milliseconds) -> TestTime(test, milliseconds) }))
        } catch (_: IOException) {
            return
        }
    }
}

private val parametersAndIndexes = Regex("""(?<=\S)(\([^()]*\))?(\[.*])?$""", RegexOption.DOT_MATCHES_ALL)

private fun TestDescriptor.exclusionPattern(): String? {
    val reportedClass = className ?: return null
    // Gradle reports a nested class as Outer.Inner, but its filter needs Outer$Inner on the JVM. Only a wildcard
    // matches on all targets.
    val binaryClass =
        generateSequence(parent) { it.parent }.map { it.name }.firstOrNull { it.replace('$', '.') == reportedClass }
    return "${(binaryClass ?: reportedClass).replace('$', '*')}.${name.replaceFirst(parametersAndIndexes, "")}"
}
