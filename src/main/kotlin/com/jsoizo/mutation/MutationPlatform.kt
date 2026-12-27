package com.jsoizo.mutation

/** A Kotlin platform supported by mutation testing. */
enum class MutationPlatform(internal val runtimeSource: String) {
    JVM("jvm.kt"),
    MACOS_ARM64("macosArm64.kt"),
}
