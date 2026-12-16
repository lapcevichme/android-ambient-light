import com.vanniktech.maven.publish.AndroidSingleVariantLibrary
import com.vanniktech.maven.publish.JavadocJar
import com.vanniktech.maven.publish.SourcesJar
import org.jetbrains.kotlin.gradle.dsl.KotlinVersion

plugins {
    alias(libs.plugins.android.library)
    alias(libs.plugins.dokka)
    alias(libs.plugins.vanniktech.maven.publish)
}

android {
    namespace = "io.github.lapcevichme.ambientlight.core"
    compileSdk = 35

    defaultConfig {
        minSdk = 24

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        consumerProguardFiles("consumer-rules.pro")
    }

    buildTypes {
        release {
            isMinifyEnabled = false
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_11
        targetCompatibility = JavaVersion.VERSION_11
    }

    testOptions {
        unitTests.isReturnDefaultValues = true
    }
}

kotlin {
    explicitApi()
    compilerOptions {
        apiVersion.set(KotlinVersion.KOTLIN_2_0)
        languageVersion.set(KotlinVersion.KOTLIN_2_0)
    }
}

dependencies {
    implementation(libs.androidx.annotation)
    compileOnly(libs.androidx.compose.runtime.annotation)

    testImplementation(libs.junit)
    androidTestImplementation(libs.androidx.junit)
    androidTestImplementation(libs.androidx.espresso.core)
}

mavenPublishing {
    publishToMavenCentral(automaticRelease = false)
    val hasSigningKey = providers.gradleProperty("signingInMemoryKey").isPresent ||
        providers.gradleProperty("signing.keyId").isPresent ||
        providers.gradleProperty("signing.gnupg.keyName").isPresent
    if (hasSigningKey) {
        signAllPublications()
    }

    coordinates(
        groupId = providers.gradleProperty("GROUP").get(),
        artifactId = "ambientlight-core",
        version = providers.gradleProperty("VERSION_NAME").get(),
    )

    configure(
        AndroidSingleVariantLibrary(
            javadocJar = JavadocJar.Dokka("dokkaGeneratePublicationHtml"),
            sourcesJar = SourcesJar.Sources(),
            variant = "release",
        )
    )

    pom {
        name.set("AmbientLight Core")
        description.set("Real-time YouTube-style ambient light engine and Android View backdrop for video and image content.")
        inceptionYear.set("2026")
        url.set("https://github.com/lapcevichme/android-ambient-light")

        licenses {
            license {
                name.set("MIT License")
                url.set("https://opensource.org/licenses/MIT")
                distribution.set("repo")
            }
        }
        developers {
            developer {
                id.set("lapcevichme")
                name.set("lapcevichme")
                url.set("https://github.com/lapcevichme")
            }
        }
        scm {
            url.set("https://github.com/lapcevichme/android-ambient-light")
            connection.set("scm:git:git://github.com/lapcevichme/android-ambient-light.git")
            developerConnection.set("scm:git:ssh://git@github.com/lapcevichme/android-ambient-light.git")
        }
    }
}
