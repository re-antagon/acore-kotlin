plugins {
    kotlin("jvm") version "2.3.0"
    id("com.gradleup.shadow") version "9.2.2"
}

group = "org.antagon"
version = "1.7.1"

java {
    sourceCompatibility = JavaVersion.VERSION_25
    targetCompatibility = JavaVersion.VERSION_25
}

kotlin {
    jvmToolchain(25)
}

repositories {
    mavenCentral()
    maven("https://repo.papermc.io/repository/maven-public/")
    maven("https://oss.sonatype.org/content/groups/public/")
    maven("https://jitpack.io")
    maven("https://mvn.lumine.io/repository/maven-public/")
    maven("https://repo.codemc.org/repository/maven-public/")
    maven("https://maven.playpro.com/")
    maven("https://repo.extendedclip.com/releases/")
    exclusiveContent {
        forRepository { maven("https://repo.groupez.dev/releases/") }
        filter { includeGroup("fr.maxlego08.menu") }
    }
    exclusiveContent {
        forRepository { maven("https://repo.nightexpressdev.com/releases") }
        filter {
            includeGroup("su.nightexpress.excellenteconomy")
            includeGroup("su.nightexpress.nightcore")
        }
    }
}

dependencies {
    compileOnly("io.papermc.paper:paper-api:26.3.build.256-stable")
    compileOnly("fr.maxlego08.menu:zmenu-api:1.1.2.1") { isTransitive = false }
    compileOnly("com.github.retrooper:packetevents-spigot:2.14.0")   // PacketEvents API
    compileOnly("net.coreprotect:coreprotect:24.1")                  // CoreProtect API
    compileOnly("com.github.ajneb97:ConditionalEvents:4.65.1")       // Conditional Events api
    compileOnly("io.lumine:Mythic-Dist:5.14.0")                      // Mythic Mobs api
    compileOnly("net.luckperms:api:5.5")                             // LuckPerms api
    compileOnly("me.clip:placeholderapi:2.12.3")                    // PlaceholderAPI
    compileOnly("su.nightexpress.excellenteconomy:ExcellentEconomy:2.8.0") // ExcellentEconomy api
    compileOnly("su.nightexpress.nightcore:main:2.16.7")             // Nightcore API
    compileOnly("org.xerial:sqlite-jdbc:3.54.1.0")                   // SQLite JDBC API
    compileOnly("com.github.MilkBowl:VaultAPI:1.7.1") {              // Vault api
        exclude(group = "org.bukkit", module = "bukkit")
        exclude(group = "org.bukkit", module = "craftbukkit")
    }
    implementation(kotlin("stdlib"))
    implementation("org.reflections:reflections:0.10.2")
    testImplementation(kotlin("test-junit"))
    testImplementation("io.papermc.paper:paper-api:26.3.build.256-stable")
    testImplementation("org.xerial:sqlite-jdbc:3.54.1.0")
}

tasks.processResources {
    val props = mapOf("version" to version)
    inputs.properties(props)
    filteringCharset = "UTF-8"
    filesMatching(listOf("plugin.yml", "paper-plugin.yml")) {
        expand(props)
    }
}

tasks.jar {
    enabled = false
}

tasks.shadowJar {
    archiveClassifier.set("")
    exclude("fr/maxlego08/menu/**")
}

tasks.build {
    dependsOn(tasks.shadowJar)
}

tasks.register<Exec>("bench") {
    group = "verification"
    description = "Runs the automated performance benchmarking harness with Mineflayer and Spark"
    dependsOn(tasks.shadowJar)

    val moduleName = project.findProperty("module") as? String ?: "villager-transport"
    val botCount = project.findProperty("bots") as? String
    val durationSec = project.findProperty("duration") as? String

    val cmd = mutableListOf("node", "runner.js", "--module", moduleName)
    if (botCount != null) {
        cmd.add("--bots")
        cmd.add(botCount)
    }
    if (durationSec != null) {
        cmd.add("--duration")
        cmd.add(durationSec)
    }

    workingDir = file("bench")
    commandLine(cmd)
}
