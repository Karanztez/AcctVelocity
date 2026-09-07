import org.jetbrains.gradle.ext.settings
import org.jetbrains.gradle.ext.taskTriggers

// Built as :velocity from AcctMN / AcctAcount (`./gradlew shadowJar`).
// Standalone `./gradlew build` in this folder still works as a single-project build.

plugins {
    alias(libs.plugins.kotlin.jvm)
    alias(libs.plugins.shadow)
    alias(libs.plugins.run.velocity)
    alias(libs.plugins.idea.ext)
    id("eclipse")
}

group = "acctMN"
version = "1.0.5"

repositories {
    mavenCentral()
    maven("https://repo.papermc.io/repository/maven-public/")
    maven("https://repo.codemc.io/repository/maven-public/")
    maven("https://repo.opencollab.dev/main/")
    maven("https://repo.opencollab.dev/maven-releases/")
    maven("https://repo.opencollab.dev/maven-snapshots/")
}

dependencies {
    compileOnly(libs.velocity.api)
    compileOnly(libs.skinsrestorer.api)
    compileOnly(libs.floodgate.api)

    implementation(libs.kotlin.stdlib)
    implementation(libs.gson)
    implementation(libs.mongodb.driver)
    implementation(libs.bcrypt)
    implementation(libs.hikaricp)
    implementation(libs.mysql.connector)
    implementation(libs.sqlite.jdbc)
    implementation(libs.jda) {
        exclude(group = "org.jetbrains.kotlinx", module = "kotlinx-coroutines-core")
    }
}

val templateSource = file("src/main/templates")
val templateDest = layout.buildDirectory.dir("generated/sources/templates")

val generateTemplates = tasks.register<Copy>("generateTemplates") {
    val props = mapOf("version" to project.version)
    inputs.properties(props)
    from(templateSource)
    into(templateDest)
    expand(props)
}

sourceSets.main {
    java.srcDir(generateTemplates.map { it.outputs })
    resources.srcDir(generateTemplates.map { it.outputs })
}

tasks {
    processResources {
        dependsOn(generateTemplates)
    }

    compileJava {
        dependsOn(generateTemplates)
    }

    shadowJar {
        archiveFileName.set("AcctVelocity-${project.version}.jar")
        archiveClassifier.set("")
        duplicatesStrategy = DuplicatesStrategy.EXCLUDE
        exclude("META-INF/*.SF")
        exclude("META-INF/*.DSA")
        exclude("META-INF/*.RSA")
        exclude("META-INF/versions/**")
        exclude("META-INF/INDEX.LIST")
        exclude("META-INF/LICENSE*")
        exclude("META-INF/NOTICE*")
        exclude("module-info.class")
    }

    assemble {
        dependsOn(shadowJar)
    }

    runVelocity {
        velocityVersion(libs.versions.velocity.get())
    }
}

kotlin {
    jvmToolchain(25)
}

// idea-ext's `project` is only available on the Gradle root.
// When this module is included from AcctMN, skip it — generateTemplates
// already runs before compileJava / processResources.
if (parent == null) {
    idea {
        project {
            settings {
                taskTriggers {
                    afterSync(generateTemplates)
                }
            }
        }
    }
}

eclipse {
    synchronizationTasks(generateTemplates)
}
