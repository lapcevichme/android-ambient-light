import com.vanniktech.maven.publish.AndroidSingleVariantLibrary
import com.vanniktech.maven.publish.JavadocJar
import com.vanniktech.maven.publish.SourcesJar
import org.jetbrains.kotlin.gradle.dsl.KotlinVersion

plugins {
    alias(libs.plugins.android.library)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.dokka)
    alias(libs.plugins.vanniktech.maven.publish)
}

android {
    namespace = "io.github.lapcevichme.ambientlight.compose"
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

    buildFeatures {
        compose = true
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
    api(project(":ambientlight-core"))
    api(libs.androidx.compose.ui.lib)
    api(libs.androidx.compose.ui.graphics.lib)
    api(libs.androidx.compose.foundation.lib)
    implementation(libs.androidx.lifecycle.runtime.compose.lib)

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
        artifactId = "ambientlight-compose",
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
        name.set("AmbientLight Compose")
        description.set("Native Jetpack Compose modifiers and containers for AmbientLight.")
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
