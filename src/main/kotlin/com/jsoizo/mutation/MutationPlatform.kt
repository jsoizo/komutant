package com.jsoizo.mutation

/** A Kotlin platform supported by mutation testing. */
enum class MutationPlatform(internal val backend: Backend) {
    JVM(Backend.JVM),

    /** Host tests of a module that applies `com.android.kotlin.multiplatform.library`. */
    ANDROID(Backend.JVM),
    MACOS_ARM64(Backend.NATIVE),
    IOS_SIMULATOR_ARM64(Backend.NATIVE),
}

internal enum class Backend(val runtimeSource: String) {
    JVM("jvm.kt"),
    NATIVE("native.kt"),
}
