import net.minecrell.pluginyml.bukkit.BukkitPluginDescription

plugins {
    `java-library`
    alias(libs.plugins.lombok)
    alias(libs.plugins.plugin.yml)
    alias(libs.plugins.sonarqube)
    alias(libs.plugins.shadow)
}

repositories {
    mavenCentral()
    // mavenLocal() - Only use this for testing if ever

    maven("https://maven.buildtheearth.net/releases") // Porkchop Lib republished as Release
    maven("https://maven.smyler.net/releases/")
    maven("https://repo.lushplugins.org/releases") // PluginUpdater
    maven("https://mvn.alps-bte.com/repository/alps-bte/") // AlpsLib

    exclusiveContent {
        forRepository {
            maven {
                url = uri("https://repo.papermc.io/repository/maven-public/")
            }
        }
        // Ensure papermc repo is only used for paper dependencies
        // Paper also proxies maven central, which has some issues - see https://github.com/PaperMC/Paper/issues/13987
        filter {
            includeGroup("io.papermc")
            includeGroup("io.papermc.paper")
            includeGroup("net.md-5")
            includeGroup("com.mojang")
        }
    }
}

dependencies {
    paperLibrary(libs.alpslib.utils) {
        exclude(group = "com.github.cryptomorin", module = "XSeries")
    }
    paperLibrary(libs.terraminusminus) {
        exclude(group = "net.daporkchop.lib", module = "binary")
    }
    paperLibrary(libs.daporkchop.lib.binary)
    implementation(libs.bstats)
    paperLibrary(libs.pluginupdater.common) {
        exclude(group = "com.google.guava", module = "guava")
    }
    compileOnly(libs.jspecify) // We already have jspecify though paper
    paperLibrary(libs.pluginupdater.paper)
    compileOnly(libs.paper.api)
    // Terra+- itself doesn't need Jackson, but we are hitting this JDK bug: https://bugs.openjdk.org/browse/JDK-8305250.
    // Having a direct compile dependency on Jackson gets rid of the unnecessary warning.
    compileOnly(libs.jackson.databind)
    compileOnly(libs.jetbrains.annotations)
}

group = "de.btegermany"
version = "1.7.2-SNAPSHOT"
description = "A plugin which implements the terra-- api in a paper plugin"
java.sourceCompatibility = JavaVersion.VERSION_25

tasks.withType<JavaCompile> {
    options.encoding = "UTF-8"
}

tasks.withType<Javadoc> {
    options.encoding = "UTF-8"
}

paper {
    website = "https://bte-germany.de"

    main = "de.btegermany.terraplusminus.Terraplusminus"

    apiVersion = "1.21"

    load = BukkitPluginDescription.PluginLoadOrder.STARTUP
    authors = listOf("meysster", "Nudlsupp", "Nachwahl", "Zoriot", "R3tuxn")

    prefix = "T+-"

    loader = "de.btegermany.terraplusminus.PluginLibrariesLoader"
    generateLibrariesJson = true // https://docs.eldoria.de/pluginyml/libraries/#paper

    // t+-.tpll is the parent of t+-.tpll.ungenerated-chunks, so granting t+-.tpll implicitly grants teleporting into
    // ungenerated chunks and existing setups keep working. Deny the child node explicitly (e.g. for visitors) to
    // prevent players from generating new chunks via /tpll - see https://github.com/BTE-Germany/TerraPlusMinus/issues/74
    // The OP defaults match the behaviour of the previously undeclared nodes, please don't change them lightly.
    permissions {
        register("t+-.tpll") {
            description = "Allows usage of /tpll"
            default = BukkitPluginDescription.Permission.Default.OP
            children = listOf("t+-.tpll.ungenerated-chunks")
        }
        register("t+-.tpll.ungenerated-chunks") {
            description = "Allows /tpll into chunks which are not generated yet. Inherited from t+-.tpll - deny it explicitly to prevent players from generating new chunks"
            default = BukkitPluginDescription.Permission.Default.OP
        }
    }
}

tasks {
    generatePaperPluginDescription {
        useDefaultCentralProxy()
    }
}

tasks.jar {
    archiveClassifier = "UNSHADED"
    enabled = false // Disable the default jar task since we are using shadowJar
}

tasks.shadowJar {
    archiveClassifier = ""
    relocate(
        "org.bstats",
        "de.btegermany.terraplusminus.libs.bstats"
    )
}

tasks.assemble {
    dependsOn(tasks.shadowJar) // Ensure that the shadowJar task runs before the build task
}
