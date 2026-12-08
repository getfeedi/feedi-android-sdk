# Android SDK Architecture

Feedi Android is a small headless SDK. It intentionally avoids UI, analytics, device identifiers, screenshot capture, storage, and retry queues.

## Public Surface

- `Feedi`: shared facade for apps that want a single global configuration point.
- `FeediClient`: instance-based client for apps that prefer dependency injection.
- `FeediFeedbackSubmitting`: narrow interface for app-level unit tests.
- `FeediReceipt`: returned receipt with Feedi's feedback id and receive time, readable as `receivedAtEpochMillis` on every API level or as a `java.time.Instant` (`receivedAt`, API 26+ or desugaring).
- `FeediError`: typed errors for validation, configuration, transport, decoding, and API status failures.

## Data Flow

1. App calls `Feedi.configure(context, apiKey)` once. The context-free `Feedi.configure(apiKey)` overloads cannot read the package name; submitting through them throws `FeediError.InvalidConfiguration` before any request is sent.
2. App calls suspending `submitFeedback(message, userEmail, customMetadata)` from its own UI or domain code.
3. The SDK trims and validates the message, optional email, and custom metadata locally before transport.
4. By default, the SDK adds a narrow built-in metadata object: app version, build number, Android version, and locale. `includeBuiltInMetadata = false` sends an empty `metadata` object without reading those values. `appIdentifier` is always read from the context and sent. The SDK does not collect device identifiers.
5. Blocking `HttpURLConnection` work runs inside the configured I/O dispatcher.
6. The SDK sends `POST /v1/feedback` with `Authorization: Bearer <public key>` and a fixed `User-Agent: feedi-android-sdk/<version>`. The fixed agent replaces Android's default, which would otherwise disclose the device model, build id, and OS version. Redirects are not followed, and at most 64 KiB of a response is read.
7. The SDK decodes the receipt response without `java.time` and returns it to the app.

## API Levels

`minSdk` is 24. `java.time` only exists on API 26+, and apps with a lower `minSdk` may not enable core library desugaring, so the submit path never touches it: `UtcTimestamp` parses the receipt's ISO-8601 `receivedAt` (the same UTC `Z` forms `Instant.parse` accepts) into epoch seconds and nanoseconds, and `FeediReceipt` stores those primitives. Only `FeediReceipt`'s `Instant` members (`receivedAt`, `component2`, `copy`, and the `Instant` constructor) reference `java.time`; they are annotated `@RequiresApi(26)` so consumer lint flags them below API 26 (except destructuring through `component2`, which lint does not check). `ReceiptJsonTest` enforces both halves: no other class may reference `java.time`, and a full submit runs under a class loader that hides `java.time`.

Newer platform APIs are guarded by `Build.VERSION.SDK_INT` (`PackageInfoFlags` on 33+, `longVersionCode` on 28+). The locale tag is cut before its first BCP 47 extension subtag instead of calling `Locale.stripExtensions()` (API 26). `lint` must report no `NewApi` errors.

## Dependency Policy

Runtime code uses Kotlin, `kotlinx-coroutines-core`, and Android/Java platform APIs. `androidx.annotation` is a compile-only dependency for `@RequiresApi`; the annotation has class retention, so it is neither needed at runtime nor listed in the POM. The current transport is `HttpURLConnection` to avoid OkHttp or another HTTP runtime dependency. Tests use Kotlin's standard test dependency, coroutine test utilities, JUnit4, and `org.json` only to provide a real JSON implementation for local JVM unit tests.

## Threading

The public submission API is coroutine-first. Callers do not need to choose a dispatcher for the network request; `FeediClient` validates on the caller context, snapshots configuration atomically, then switches to its internal I/O dispatcher for blocking transport.

Shared facade configuration is stored in an atomic client reference. Each `FeediClient` stores its configured state in an `AtomicReference`, so concurrent configure/submit calls see either the previous complete configuration or the next complete configuration.

## API Contract

The request body is:

```json
{
  "message": "The settings screen is confusing.",
  "email": "user@example.com",
  "appIdentifier": "com.example.app",
  "metadata": {
    "appVersion": "1.0",
    "buildNumber": "42",
    "androidVersion": "15",
    "locale": "en-US"
  },
  "customMetadata": {
    "screen": "settings"
  }
}
```

`email` and `customMetadata` are optional. Local email validation mirrors the API's rule (plain ASCII addresses). `locale` is language, script, and region only; Unicode and private-use extensions are stripped. `metadata` is always sent; by default it contains only non-identifying app/runtime fields, and it is `{}` when `includeBuiltInMetadata` is false. `appIdentifier` is always the app's package name, captured automatically and sent as a dedicated top-level field so the backend can verify it matches the app the write key belongs to; a mismatch is rejected with HTTP 403.

Configuration is intentionally strict. Public write keys must be Feedi public write keys (region-segmented, e.g. `feedi_us_pk_...` / `feedi_eu_pk_...`), API base URLs must be valid absolute URLs, and non-local endpoints must use HTTPS so feedback payloads and write keys are not sent over cleartext transport.

## Non-Goals

- Built-in feedback UI.
- Offline persistence or retries.
- Device metadata collection.
- Screenshot or attachment capture.
- Analytics-style event collection.
