package dev.feedi

internal object SdkInfo {
    /** Must match `version` in `build.gradle.kts`; `SdkInfoTest` fails the build on drift. */
    const val version: String = "1.2.0"

    /**
     * Fixed `User-Agent` for every request. Without it Android appends its
     * default agent, which carries the device model, build id, and OS version.
     */
    const val userAgent: String = "feedi-android-sdk/$version"
}
