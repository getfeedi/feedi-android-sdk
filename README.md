# Feedi Android SDK

[![CI](https://github.com/getfeedi/feedi-android-sdk/actions/workflows/ci.yml/badge.svg)](https://github.com/getfeedi/feedi-android-sdk/actions/workflows/ci.yml)
[![Kotlin](https://img.shields.io/badge/Kotlin-first-7F52FF.svg?logo=kotlin&logoColor=white)](https://kotlinlang.org)
[![Platform](https://img.shields.io/badge/Android-API%2024%2B-3DDC84.svg?logo=android&logoColor=white)](https://developer.android.com)
[![Maven Central](https://img.shields.io/badge/Maven%20Central-dev.feedi-blue.svg)](https://central.sonatype.com/artifact/dev.feedi/feedi-android-sdk)
[![License: MIT](https://img.shields.io/badge/License-MIT-yellow.svg)](LICENSE)

Feedi is a lightweight, headless feedback SDK for Android apps. It lets an app submit user-written feedback to Feedi while keeping the app's own UI, state, and presentation logic fully under app control.

The SDK has no built-in UI, no screenshot capture, no analytics collection, no device identifiers, no offline queue, and no persistent logging. Runtime code uses Kotlin plus Java/Android platform APIs.

## Requirements

- Kotlin Android app
- Android API 24 or newer (`minSdk`), compiled against API 33 or newer (`compileSdk`)
- No core library desugaring needed; see [Receipt](#receipt) for the one `java.time` accessor
- Java 8-compatible runtime bytecode
- Android `INTERNET` permission, declared by the SDK manifest and merged into the consuming app

```xml
<uses-permission android:name="android.permission.INTERNET" />
```

## Install

Feedi is distributed through Maven Central. Add the dependency to your app
module (`mavenCentral()` is already in the default repositories of new Android
projects; add it if yours doesn't have it):

```kotlin
dependencies {
    implementation("dev.feedi:feedi-android-sdk:1.2.0")
}
```

## Configure

Use the public app write key returned by the Feedi dashboard. Public write keys are region-segmented (for example `feedi_us_pk_...` or `feedi_eu_pk_...`) and are safe to embed in an app binary.

```kotlin
import dev.feedi.Feedi

Feedi.configure(
    context = applicationContext,
    apiKey = "feedi_eu_pk_...",
)
```

`context` is used for built-in app metadata (app version, build number, Android version, and locale) and to read the app's package name. The package name is sent automatically with every submission so the backend can verify it matches the app the write key belongs to; a mismatch is rejected with HTTP 403. Use the `feedi_eu_pk_...` or `feedi_us_pk_...` key for the region you chose when registering the app.

Built-in app metadata is included by default. Pass `includeBuiltInMetadata = false` to omit app version, build number, Android version, and locale. The package name (`appIdentifier`) is still read and sent, and custom metadata and email are unchanged:

```kotlin
Feedi.configure(
    context = applicationContext,
    apiKey = "feedi_eu_pk_...",
    includeBuiltInMetadata = false,
)
```

Feedi rejects blank keys, keys that are not Feedi public write keys, malformed API base URLs, and non-HTTPS API base URLs. A blank or non-public key throws `FeediError.InvalidConfiguration` from `configure`. Plain HTTP is accepted only for the loopback hosts `localhost`, `127.0.0.1`, and `[::1]`. To reach a development server on your machine from an emulator or device, forward the port with `adb reverse tcp:8787 tcp:8787` and use `http://localhost:8787`; Android also needs cleartext traffic allowed for `localhost` in your debug network security config.

### Always configure with a context

Always pass `context`. There is a context-free `Feedi.configure(apiKey = "...")` overload, but without a context the SDK cannot read the package name, and the API rejects a submission with no `appIdentifier`. Since 1.1.1 the SDK catches this locally: `submitFeedback` throws `FeediError.InvalidConfiguration` and **no request is sent**. (1.1.0 and earlier sent the request and surfaced the API's rejection as `FeediError.RequestFailed(400)`.)

```kotlin
// Correct — package name is derived from context and sent on every submission.
Feedi.configure(context = applicationContext, apiKey = "feedi_eu_pk_...")

// Wrong — no app identifier, every submitFeedback(...) throws InvalidConfiguration.
Feedi.configure(apiKey = "feedi_eu_pk_...")
```

A `FeediClient` constructed with a context keeps it: calling a context-free `configure(apiKey = ...)` on that client later (for example to switch keys) still sends the package name.

### Package name must match

The SDK automatically reads `context.packageName` and sends it as `appIdentifier` on every submission. **The Feedi backend requires this to match — exactly and case-sensitively — the Package name you registered for the app in the Feedi dashboard.** A mismatch is rejected with HTTP 403 `app_identifier_mismatch`, surfaced by the SDK as `FeediError.AppIdentifierMismatch`.

So the Package name you enter in the dashboard when creating the app must equal the app's real `applicationId` from your app-level `build.gradle`, for example:

```kotlin
android {
    defaultConfig {
        applicationId = "com.example.myapp" // must equal the dashboard Package name
    }
}
```

This is set in the dashboard, not in code — the SDK never lets you override the identifier it derives from the running app.

If a build type or flavor changes the package name (for example `applicationIdSuffix ".dev"` makes `com.example.myapp.dev`), add that identifier as a **build variant** in the dashboard (Setup tab > Build variants); otherwise those builds fail with `FeediError.AppIdentifierMismatch`. Variants share the same write key.

## Submit Feedback

`submitFeedback` is a suspending function and is safe to call from the main thread. Feedi moves blocking network I/O onto its internal I/O dispatcher.

```kotlin
viewModelScope.launch {
    val receipt = Feedi.submitFeedback(
        message = "I could not finish onboarding.",
        userEmail = "founder@example.com",
        customMetadata = mapOf(
            "screen" to "onboarding",
        ),
    )
}
```

`userEmail` and `customMetadata` are optional. The message, email, and custom metadata are validated locally before any network request is sent, using the same rules the API enforces. Email must be a plain ASCII address such as `name@example.com`; internationalized addresses (non-ASCII local parts or domains) are not accepted by the API and throw `FeediError.InvalidEmail`.

Feedi does not queue, retry, or persist feedback locally. If you want background retry behavior, call the SDK from your own WorkManager job or app-owned queue.

## Verify Your Setup

Before (or while) wiring the SDK in, confirm that your public write key and app identifier line up by submitting a test feedback directly with `curl`. Replace the key with your real public write key and set `appIdentifier` to the exact Package name you registered in the dashboard (the same value as your app's `applicationId`):

```bash
curl -i -X POST https://api.feedi.dev/v1/feedback \
  -H "Authorization: Bearer feedi_eu_pk_REPLACE_WITH_PUBLIC_WRITE_KEY" \
  -H "Content-Type: application/json" \
  -d '{"message":"Test from setup","appIdentifier":"com.example.myapp","metadata":{}}'
```

Read the HTTP status line:

- **201 Created** — success. The test feedback appears in your dashboard inbox.
- **403** (`app_identifier_mismatch`) — the `appIdentifier` does not match the app this write key belongs to. Fix the Package name in the dashboard or the `appIdentifier`/`applicationId` so they match exactly.
- **401** — the key is wrong, inactive, or not a public write key.

## Receipt

`submitFeedback` returns a `FeediReceipt` with Feedi's feedback `id` and the time Feedi received it. Read the time with `receivedAtEpochMillis` (milliseconds since the Unix epoch, UTC), which works on every supported Android version:

```kotlin
val receipt = Feedi.submitFeedback(message = "The import screen is confusing.")
val receivedAt = java.util.Date(receipt.receivedAtEpochMillis)
```

`receivedAt` returns the same time as a `java.time.Instant`. `java.time` exists only on API 26 and newer, so on API 24 and 25 `receivedAt` needs [core library desugaring](https://developer.android.com/studio/write/java8-support#library-desugaring); without it, reading `receivedAt` throws `NoClassDefFoundError`. The same applies to the other `Instant` members: the `FeediReceipt(id, receivedAt)` constructor, `copy`, and destructuring the timestamp (`val (id, receivedAt) = receipt`). They are annotated `@RequiresApi(26)`, so in apps with a `minSdk` below 26 lint flags `receivedAt`, `copy`, and the constructor. Lint does not flag destructuring, so on API 24 and 25 read `receipt.id` and `receipt.receivedAtEpochMillis` instead of destructuring the receipt. Submitting feedback and decoding the receipt never use `java.time`, so a successful submit works on every supported version either way.

## Testable App Code

App code that needs unit tests can depend on the narrow interface instead of the global facade:

```kotlin
import dev.feedi.Feedi
import dev.feedi.FeediFeedbackSubmitting
import dev.feedi.FeediReceipt

class SettingsFeedbackController(
    private val feedback: FeediFeedbackSubmitting = Feedi,
) {
    suspend fun submit(message: String, userEmail: String?): FeediReceipt {
        return feedback.submitFeedback(
            message = message,
            userEmail = userEmail,
            customMetadata = mapOf("screen" to "settings"),
        )
    }
}
```

A fake can return `FeediReceipt(id = "fb_test", receivedAtEpochMillis = 0L)`, which works on every API level.

## API Behavior

- Sends `POST /v1/feedback` to `https://api.feedi.dev` by default.
- Sends `Authorization: Bearer <public key>`.
- Sends a fixed `User-Agent: feedi-android-sdk/<version>`, replacing Android's default agent so the device model, build id, and OS version are never sent implicitly.
- Does not follow redirects; a `3xx` response throws `FeediError.RequestFailed`.
- Sends `locale` as language, script, and region only (for example `en-US`); per-user Unicode extensions such as calendar, numbering system, or first day of week are stripped.
- Encodes `message`, optional `email`, the app's `appIdentifier` (package name), built-in `metadata`, and `customMetadata` as JSON.
- Built-in metadata can be omitted with `includeBuiltInMetadata = false`; `metadata` is sent as `{}` while `appIdentifier` remains required.
- Returns a `FeediReceipt` for 2xx responses: `id`, `receivedAtEpochMillis` (every API level), and `receivedAt` as a `java.time.Instant` (API 26+ or desugaring; see [Receipt](#receipt)).
- Throws `FeediError.RateLimited` for HTTP 429 and `FeediError.ServerUnavailable` for HTTP 503. A `403` response throws `FeediError.AppIdentifierMismatch`, meaning the package name did not match the registered app.

## No Lock-In

Feedback you collect through Feedi is yours. Submissions are stored in the region
you choose (EU or US), are exportable, and can be fanned out to your own backend
via signed webhooks. Nothing in this SDK ties your app to Feedi at the binary
level: it is a thin `POST /v1/feedback` client you can read end to end, so you can
swap the endpoint or replace the SDK at any time. See the docs at
[feedi.dev](https://feedi.dev) for export and webhook details.

## Development

Run the SDK test suite:

```bash
JAVA_HOME="/Applications/Android Studio.app/Contents/jbr/Contents/Home" \
ANDROID_HOME="$HOME/Library/Android/sdk" \
./gradlew testDebugUnitTest
```

To try unreleased changes from a sample app, publish to your local Maven
repository and add `mavenLocal()` to the app's repositories:

```bash
./gradlew publishToMavenLocal
```

Release steps for Maven Central are documented in [docs/publishing.md](docs/publishing.md).

Architecture notes live in [docs/android-sdk-architecture.md](docs/android-sdk-architecture.md).
