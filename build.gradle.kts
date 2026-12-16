import kotlinx.validation.KotlinApiBuildTask
import kotlinx.validation.KotlinApiCompareTask
import org.gradle.api.DefaultTask
import org.gradle.api.GradleException
import org.gradle.api.artifacts.component.ModuleComponentIdentifier
import org.gradle.api.provider.ListProperty
import org.gradle.api.provider.Property
import org.gradle.api.provider.SetProperty
import org.gradle.api.tasks.Input
import org.gradle.api.tasks.Sync
import org.gradle.api.tasks.TaskAction

// Top-level build file where you can add configuration options common to all sub-projects/modules.
plugins {
    alias(libs.plugins.android.application) apply false
    alias(libs.plugins.kotlin.compose) apply false
    alias(libs.plugins.android.library) apply false
    alias(libs.plugins.binary.compatibility.validator) apply false
    alias(libs.plugins.dokka) apply false
    alias(libs.plugins.vanniktech.maven.publish) apply false
}

abstract class CheckDependencyBoundariesTask : DefaultTask() {
    @get:Input
    abstract val modulePath: Property<String>

    @get:Input
    abstract val resolvedCoordinates: SetProperty<String>

    @get:Input
    abstract val forbiddenPrefixes: ListProperty<String>

    @TaskAction
    fun check() {
        val coordinates = resolvedCoordinates.get()
        val prefixes = forbiddenPrefixes.get()
        val violations = coordinates
            .filter { coord -> prefixes.any { prefix -> coord.startsWith(prefix) } }
            .sorted()

        if (violations.isNotEmpty()) {
            throw GradleException(
                "Forbidden runtime dependencies detected in ${modulePath.get()} releaseRuntimeClasspath:\n" +
                    violations.joinToString(separator = "\n") { "  - $it" }
            )
        }
        logger.lifecycle(
            "Dependency boundaries OK for ${modulePath.get()} (${coordinates.size} runtime artifacts checked)."
        )
    }
}

val moduleForbiddenRuntimePrefixes: Map<String, List<String>> = mapOf(
    ":ambientlight-core" to listOf(
        "androidx.compose.",
        "androidx.core:core-ktx",
        "com.google.android.material:",
        "org.jetbrains.kotlinx:kotlinx-coroutines",
        "androidx.media3:",
    ),
    ":ambientlight-compose" to listOf(
        "androidx.compose.material3:",
        "androidx.compose.material:material-icons",
        "androidx.media3:",
        "com.google.android.material:",
    ),
)

val publishedLibraryModules: List<String> = moduleForbiddenRuntimePrefixes.keys.toList()

val bcvWorkerRuntime = configurations.create("bcvWorkerRuntime") {
    isCanBeConsumed = false
    isCanBeResolved = true
}

dependencies {
    bcvWorkerRuntime("org.jetbrains.kotlinx:binary-compatibility-validator:${libs.versions.binaryCompatibilityValidator.get()}")
    bcvWorkerRuntime("org.jetbrains.kotlin:kotlin-metadata-jvm:${libs.versions.kotlin.get()}")
}

moduleForbiddenRuntimePrefixes.forEach { (modulePath, forbiddenPrefixes) ->
    project(modulePath) {
        plugins.withId("com.android.library") {
            val checkDependencyBoundaries = tasks.register<CheckDependencyBoundariesTask>("checkDependencyBoundaries") {
                group = "verification"
                description = "Verifies that forbidden dependencies do not leak into $modulePath releaseRuntimeClasspath."
                this.modulePath.set(modulePath)
                this.forbiddenPrefixes.set(forbiddenPrefixes)
                this.resolvedCoordinates.set(
                    configurations.named("releaseRuntimeClasspath").flatMap { config ->
                        config.incoming.resolutionResult.rootComponent.map { root ->
                            val visited = linkedSetOf<String>()
                            val queue = ArrayDeque<org.gradle.api.artifacts.result.ResolvedComponentResult>()
                            queue.add(root)
                            val seenIds = hashSetOf(root.id)
                            while (queue.isNotEmpty()) {
                                val current = queue.removeFirst()
                                val id = current.id
                                if (id is ModuleComponentIdentifier) {
                                    visited.add("${id.group}:${id.module}:${id.version}")
                                }
                                current.dependencies
                                    .filterIsInstance<org.gradle.api.artifacts.result.ResolvedDependencyResult>()
                                    .forEach { dep ->
                                        if (seenIds.add(dep.selected.id)) {
                                            queue.add(dep.selected)
                                        }
                                    }
                            }
                            visited
                        }
                    }
                )
            }

            // WORKAROUND: AGP 9.x built-in Kotlin drops the legacy `org.jetbrains.kotlin.android`
            // plugin ID that kotlinx-binary-compatibility-validator 0.18.x hooks for auto-registration.
            // Wire BCV's own KotlinApiBuildTask / KotlinApiCompareTask directly to AGP's release jar
            // so `apiDump` and `apiCheck` validate real compiled bytecode instead of silently skipping.
            val moduleName = project.name
            val androidNamespace = providers.provider {
                extensions.findByType(com.android.build.api.dsl.LibraryExtension::class.java)?.namespace
            }
            val apiBuild = tasks.register<KotlinApiBuildTask>("apiBuild") {
                group = "verification"
                description = "Builds the public binary API dump for $modulePath from release bytecode."
                runtimeClasspath.from(bcvWorkerRuntime)
                // Exclude AGP-generated resource/build classes from ABI tracking (matches BCV's
                // built-in Android filter that isn't applied under manual task wiring).
                ignoredClasses.addAll(
                    androidNamespace.map { ns ->
                        listOf(
                            "$ns.R",
                            "$ns.R\$attr",
                            "$ns.R\$styleable",
                            "$ns.BuildConfig",
                        )
                    }
                )
                inputJar.fileProvider(
                    tasks.named("bundleLibCompileToJarRelease").map { it.outputs.files.singleFile }
                )
                inputDependencies.from(
                    configurations.named("releaseCompileClasspath").map { config ->
                        config.incoming.artifactView {
                            attributes.attribute(
                                org.gradle.api.attributes.Attribute.of("artifactType", String::class.java),
                                "android-classes-jar",
                            )
                        }.files
                    }
                )
                outputApiFile.set(layout.buildDirectory.file("api/$moduleName.api"))
            }

            val apiCheck = tasks.register<KotlinApiCompareTask>("apiCheck") {
                group = "verification"
                description = "Checks that the compiled public binary API of $modulePath matches api/$moduleName.api."
                projectApiFile.set(layout.projectDirectory.file("api/$moduleName.api"))
                generatedApiFile.set(apiBuild.flatMap { it.outputApiFile })
            }

            tasks.register<Sync>("apiDump") {
                group = "verification"
                description = "Updates api/$moduleName.api from the compiled release binary API of $modulePath."
                from(apiBuild.flatMap { it.outputApiFile })
                into(layout.projectDirectory.dir("api"))
            }

            tasks.named("check") {
                dependsOn(apiCheck, checkDependencyBoundaries)
            }
        }
    }
}

tasks.register("checkDependencyBoundaries") {
    group = "verification"
    description = "Runs dependency boundary checks across all published library modules."
    dependsOn(publishedLibraryModules.map { "$it:checkDependencyBoundaries" })
}

tasks.register("apiCheck") {
    group = "verification"
    description = "Checks binary compatibility across all published library modules."
    dependsOn(publishedLibraryModules.map { "$it:apiCheck" })
}

tasks.register("apiDump") {
    group = "verification"
    description = "Dumps public binary API files for all published library modules."
    dependsOn(publishedLibraryModules.map { "$it:apiDump" })
}
