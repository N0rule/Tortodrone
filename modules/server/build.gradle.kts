plugins { java }

repositories { mavenCentral() }
java { toolchain { languageVersion.set(JavaLanguageVersion.of(25)) } }
tasks.withType<JavaCompile>().configureEach {
    options.release.set(25)
    options.encoding = "UTF-8"
}

/** Platforms with a bundled PostgreSQL server; the release archive carries every one. */
val supportedPostgresPlatforms = listOf(
    "linux-amd64", "linux-arm64v8", "windows-amd64", "darwin-amd64", "darwin-arm64v8")

/**
 * Native PostgreSQL servers bundled into the single JAR, so a deployment needs no database
 * installation and startup never downloads anything. A normal `./gradlew build` carries the
 * platform that builds it; `-PpostgresPlatforms=linux-amd64,windows-amd64` selects others and
 * the release archive bundles all of [supportedPostgresPlatforms].
 */
val postgresPlatforms = providers.gradleProperty("postgresPlatforms")
    .map { value ->
        val selected = value.split(',').map { it.trim() }.filter { it.isNotEmpty() }
        if (selected.isEmpty()) throw GradleException("postgresPlatforms must list at least one platform")
        val unknown = selected.filter { it !in supportedPostgresPlatforms }
        if (unknown.isNotEmpty())
            throw GradleException("Unsupported postgresPlatforms $unknown; choose from $supportedPostgresPlatforms")
        selected
    }
    .orElse(providers.provider {
        val os = providers.systemProperty("os.name").getOrElse("").lowercase()
        val arch = providers.systemProperty("os.arch").getOrElse("").lowercase()
        val host = when {
            os.contains("linux") && arch in setOf("aarch64", "arm64") -> "linux-arm64v8"
            os.contains("linux") -> "linux-amd64"
            os.contains("mac") && arch in setOf("aarch64", "arm64") -> "darwin-arm64v8"
            os.contains("mac") -> "darwin-amd64"
            os.contains("windows") -> "windows-amd64"
            else -> throw GradleException("Unsupported build platform $os/$arch; set -PpostgresPlatforms=<list>")
        }
        listOf(host)
    })

dependencies {
    implementation(project(":gameplay"))
    implementation(project(":protocol"))
    implementation(project(":world"))
    implementation(project(":content"))
    implementation(project(":core"))
    implementation("org.jline:jline:4.4.7:jdk11") { isTransitive = false }
    // Bundled PostgreSQL for deployments that do not run their own server. The native server
    // binaries travel inside the single JAR, so startup never downloads anything.
    implementation("io.zonky.test:embedded-postgres:2.2.3") {
        exclude(group = "io.zonky.test.postgres")
    }
    postgresPlatforms.get().forEach { platform ->
        runtimeOnly("io.zonky.test.postgres:embedded-postgres-binaries-$platform:17.12.0") {
            isTransitive = false
        }
    }
    // The embedded server logs through SLF4J; keep the server console free of that binding's noise.
    runtimeOnly("org.slf4j:slf4j-nop:1.7.36") { isTransitive = false }
}

// Documented edge for this project. `implementation` is not re-exported, so javac
// rejects an undeclared edge too; this verifies the declared graph at configuration
// time and keeps the check visible as a task in every build.
val expectedProjectDependencies: Set<String> = setOf(":gameplay", ":protocol", ":world", ":content", ":core")
val declaredProjectDependencies: Set<String> =
    configurations.getByName("implementation").dependencies
        .withType(org.gradle.api.artifacts.ProjectDependency::class.java)
        .map { it.path }.toSet()
if (declaredProjectDependencies != expectedProjectDependencies)
    throw GradleException(":server declares $declaredProjectDependencies; expected $expectedProjectDependencies")
val checkServerWebBoundary = tasks.register("checkServerWebBoundary") {
    group = "verification"
    description = "Verify the server package depends on the WebUI only through its server-owned seam."
    val sources = layout.projectDirectory.dir("src/main/java/org/tortodrone/server")
    inputs.dir(sources)
    doLast {
        val offenders = sources.asFile.walkTopDown()
            .filter { it.isFile && it.extension == "java" }
            .filter { it.readText().contains("org.tortodrone.web") }
            .map { it.relativeTo(sources.asFile).path }
            .sorted().toList()
        if (offenders.isNotEmpty())
            throw GradleException(":server must not reference org.tortodrone.web directly: $offenders")
    }
}
tasks.register("checkModuleGraph") {
    group = "verification"
    description = "Verify this project declares only its documented project dependencies."
    dependsOn(checkServerWebBoundary)
}
