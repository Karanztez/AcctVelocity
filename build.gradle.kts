import org.jetbrains.gradle.ext.settings
import org.jetbrains.gradle.ext.taskTriggers

plugins {
    kotlin("jvm") version "2.4.0-Beta1"
    id("xyz.jpenilla.run-velocity") version "2.3.1"
    id("org.jetbrains.gradle.plugin.idea-ext") version "1.1.8"
    id("eclipse")
}

group = "acct"
version = "1.0.0"

repositories {
    mavenCentral()
    maven("https://repo.papermc.io/repository/maven-public/")
    maven("https://mvnrepository.com/artifact/io.hotmoka/toml4j")
    maven("https://jitpack.io/")
    maven("https://repo.codemc.org/repository/maven-public/")
    maven("https://repo.codemc.io/repository/maven-public/")
    maven("https://repo.opencollab.dev/main/")
    maven("https://mvnrepository.com/artifact/org.postgresql/postgresql")
    maven("https://repo.opencollab.dev/maven-releases/")
    maven("https://repo.opencollab.dev/maven-snapshots/")
    maven("https://s01.oss.sonatype.org/content/repositories/snapshots/")
}

dependencies {
    // Velocity API - มีอยู่แล้วใน Proxy ไม่ต้องมัดรวม
    compileOnly("com.velocitypowered:velocity-api:3.5.0-SNAPSHOT")
    
    // เปลี่ยนจาก compileOnly เป็น implementation เพื่อให้โดนมัดรวมเข้า JAR
    implementation("com.github.Karanztez:AcctMNAPI:1.0.9.2")
    // implementation(project(":acctmn-common"))
    
    // SkinsRestorer API - ต้องเป็น compileOnly เพื่อไม่ให้มัดรวมไปทับกับของปลั๊กอินหลัก
    compileOnly("net.skinsrestorer:skinsrestorer-api:15.12.4")
    
    // Floodgate API - ต้องเป็น compileOnly เพื่อไม่ให้มัดรวมไปทับกับของปลั๊กอินหลัก
    compileOnly("org.geysermc.floodgate:api:2.2.5-SNAPSHOT")

    // --- จุดสำคัญ: ต้องมัดรวม Library ทั้งหมดเข้าไปใน JAR ---
    implementation(kotlin("stdlib-jdk8"))
    implementation("com.squareup.retrofit2:retrofit:2.12.0")
    implementation("com.squareup.retrofit2:converter-gson:2.12.0")
    runtimeOnly("mysql:mysql-connector-java:8.0.33")
    runtimeOnly("org.xerial:sqlite-jdbc:3.41.2.2")
    runtimeOnly("org.postgresql:postgresql:42.7.10")
    implementation("org.mongodb:mongodb-driver-sync:5.0.1")
    implementation("at.favre.lib:bcrypt:0.10.2")
    implementation("net.dv8tion:JDA:6.4.1")
    implementation("io.hotmoka:toml4j:0.7.3")
    // --- เพิ่ม Gson สำหรับจัดการ JSON ---
    implementation("com.google.code.gson:gson:2.10.1")
    
    // เพิ่ม HikariCP สำหรับจัดการ Connection Pool ให้กับ MySQL/SQLite
    implementation("com.zaxxer:HikariCP:5.1.0")
}

// --- ส่วนจัดการ Template (สร้าง velocity-plugin.json และ BuildConstants) ---
val templateSource = file("src/main/templates")
val templateDest = layout.buildDirectory.dir("generated/sources/templates")

val generateTemplates = tasks.register<Copy>("generateTemplates") {
    description = ""
    val props = mapOf("version" to project.version)
    inputs.properties(props)

    from(templateSource)
    into(templateDest)
    expand(props)
}

// แจ้ง Gradle ว่าไฟล์ที่สร้างใหม่คือส่วนหนึ่งของโปรเจกต์
sourceSets.main {
    java.srcDir(generateTemplates.map { it.outputs })
    resources.srcDir(generateTemplates.map { it.outputs })
}

tasks {
    // บังคับลำดับการทำงาน
    processResources {
        dependsOn(generateTemplates)
    }

    compileJava {
        dependsOn(generateTemplates)
    }

    // ตั้งค่า JAR Task ให้เป็นแบบ Fat JAR (รวม Library เข้าไปเอง)
    jar {
        archiveClassifier.set("")
        duplicatesStrategy = DuplicatesStrategy.EXCLUDE

        // 1. หยิบโค้ดปลั๊กอินและไฟล์ JSON ที่ถูกสร้างขึ้นใส่เข้าไป
        from(sourceSets.main.get().output)

        // 2. มัดรวม Library ทั้งหมดเข้าไปใน JAR
        dependsOn(configurations.runtimeClasspath)
        from({
            configurations.runtimeClasspath.get()
                .filter { it.name.endsWith("jar") }
                .map { zipTree(it) }
        }) {
            // แก้บั๊ก SecurityException (ลบลายเซ็นทิ้ง)
            exclude("META-INF/*.SF")
            exclude("META-INF/*.DSA")
            exclude("META-INF/*.RSA")
            exclude("META-INF/MANIFEST.MF") // กันทับซ้อน
        }
    }

    runVelocity {
        velocityVersion("3.5.0-SNAPSHOT")
    }
}

kotlin {
    jvmToolchain(25)
}

// ส่วนเชื่อมต่อ IDE ให้หาโค้ดที่ generate มาเจอ
idea {
    project {
        settings {
            taskTriggers {
                afterSync(generateTemplates)
            }
        }
    }
}

eclipse {
    synchronizationTasks(generateTemplates)
}
