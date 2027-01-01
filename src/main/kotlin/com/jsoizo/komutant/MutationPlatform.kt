package com.jsoizo.komutant

/** A Kotlin platform supported by mutation testing. */
public enum class MutationPlatform(
    internal val backend: Backend,
    internal val runtimeSource: String = backend.runtimeSource,
) {
    JVM(Backend.JVM),

    /** Host tests of a module that applies `com.android.kotlin.multiplatform.library`. */
    ANDROID(Backend.JVM),
    MACOS_ARM64(Backend.NATIVE),
    IOS_SIMULATOR_ARM64(Backend.NATIVE),
    LINUX_X64(Backend.NATIVE),
    TVOS_SIMULATOR_ARM64(Backend.NATIVE),
    WATCHOS_SIMULATOR_ARM64(Backend.NATIVE),
    MINGW_X64(Backend.NATIVE, "mingw.kt"),
    WASM_JS(Backend.JS),
    JS(Backend.JS),
    WASM_WASI(Backend.JS, "wasmWasi.kt"),
}

internal enum class Backend(val runtimeSource: String) {
    JVM("jvm.kt"),
    NATIVE("native.kt"),
    JS("node.kt"),
}
