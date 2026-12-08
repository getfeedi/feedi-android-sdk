import com.vanniktech.maven.publish.AndroidSingleVariantLibrary

plugins {
    id("com.android.library") version "9.2.0"
    id("com.vanniktech.maven.publish") version "0.36.0"
}

group = "dev.feedi"
version = "1.2.0"

android {
    namespace = "dev.feedi"
    compileSdk = 36

    defaultConfig {
        minSdk = 24

        // AGP otherwise stamps the AAR with this module's own compileSdk, which
        // blocks apps compiling against an older SDK. The newest platform API
        // the SDK references is PackageManager.PackageInfoFlags (API 33).
        aarMetadata {
            minCompileSdk = 33
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_1_8
        targetCompatibility = JavaVersion.VERSION_1_8
    }

    testOptions {
        unitTests.isReturnDefaultValues = true
        // Lets SdkInfoTest assert the User-Agent version matches the artifact version.
        unitTests.all { it.systemProperty("feedi.sdkVersion", project.version.toString()) }
    }
}

kotlin {
    explicitApi()
    compilerOptions {
        jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_1_8)
    }
}

dependencies {
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-core:1.10.2")
    // Compile-only: @RequiresApi(26) on FeediReceipt's java.time members lets consumer lint flag
    // them below API 26. It has class retention, so it adds nothing to the runtime or the POM.
    compileOnly("androidx.annotation:annotation:1.9.1")

    testImplementation("junit:junit:4.13.2")
    testImplementation(kotlin("test"))
    testImplementation("org.jetbrains.kotlinx:kotlinx-coroutines-test:1.10.2")
    testImplementation("org.json:json:20250517")
}

mavenPublishing {
    // Publishes the release AAR plus sources and an AGP-generated Javadoc jar,
    // both required by Maven Central.
    configure(
        AndroidSingleVariantLibrary(
            variant = "release",
            sourcesJar = true,
            publishJavadocJar = true,
        ),
    )

    // Targets the Central Portal (https://central.sonatype.com). Credentials and
    // the GPG signing key are read from Gradle properties / environment variables
    // (ORG_GRADLE_PROJECT_mavenCentralUsername, ORG_GRADLE_PROJECT_mavenCentralPassword,
    // ORG_GRADLE_PROJECT_signingInMemoryKey, ORG_GRADLE_PROJECT_signingInMemoryKeyPassword),
    // so no secrets live in the repository. See docs/publishing.md.
    publishToMavenCentral()

    // Sign only when a GPG key is configured (Gradle maps the
    // ORG_GRADLE_PROJECT_signingInMemoryKey env var to this property), so local
    // `publishToMavenLocal` works without a key while Central releases are signed.
    // Maven Central rejects unsigned artifacts, so release runs must provide one.
    if (providers.gradleProperty("signingInMemoryKey").isPresent) {
        signAllPublications()
    }

    coordinates(group.toString(), "feedi-android-sdk", version.toString())

    pom {
        name.set("Feedi Android SDK")
        description.set("Headless Android feedback SDK for Feedi.")
        inceptionYear.set("2026")
        url.set("https://github.com/getfeedi/feedi-android-sdk")
        licenses {
            license {
                name.set("MIT License")
                url.set("https://opensource.org/license/mit")
                distribution.set("repo")
            }
        }
        developers {
            developer {
                id.set("danielmunoz")
                name.set("Daniel Munoz")
                email.set("me@danmunoz.com")
            }
        }
        scm {
            connection.set("scm:git:https://github.com/getfeedi/feedi-android-sdk.git")
            developerConnection.set("scm:git:https://github.com/getfeedi/feedi-android-sdk.git")
            url.set("https://github.com/getfeedi/feedi-android-sdk")
        }
    }
}
