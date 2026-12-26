// Proliferate for Android: the app module (docs/ANDROID-PLAN.md 5.2).
//
// The bridge (bridge/src) and Forge come from the PC build, nothing is ported to Gradle:
//   compileBridge/bridgeJar  javac on bridge/src (minus the 4 desktop CLI tools) -> build/bridge/bridge.jar
//   Forge                    engine/forge/forge-{core,game,ai,gui}/target/*.jar (java bridge/Launcher.java setup builds them)
//                            + their Maven dependencies below, same versions as Forge's poms (not forge-gui-desktop: Swing)
//   packContent              assets: forge-res.zip (engine/forge/forge-run/res minus music, skins, sound, card-name
//                            translations), web.zip (bridge/web minus the table's test fixtures), decks-seed/, content.properties
// Signing: a release build is signed when %USERPROFILE%\.proliferate-release\android-signing.properties exists
// (fork: android-signing-wack.properties; storeFile, storePassword, keyAlias, keyPassword; outside the repository). Otherwise assembleRelease is unsigned.
// Build flavour (2026-12-17): gradlew assembleRelease = the public build (release.properties online=off in bridge.jar:
// Play with friends says "Coming soon", no online networking, invite links not registered). gradlew assembleRelease
// -Pfriends=true = the friends build: online=on in bridge.jar's release.properties, BuildConfig.ONLINE = true, the invite
// links registered, and the APK named Proliferate-<version>-android-friends.apk. Same application id and the same
// release signing for both (the signing file above is only read, never changed).

import java.security.MessageDigest
import java.util.Properties
import java.util.zip.CRC32
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import java.util.zip.ZipOutputStream

plugins {
    id("com.android.application")
}

val repo: File = rootProject.projectDir.parentFile
val appVersionText: String = File(repo, "version.txt").readText().trim()
val forgeVersion = "2.0.17-SNAPSHOT"
val forgeDir = File(repo, "engine/forge")
fun forgeJar(module: String) = File(forgeDir, "$module/target/$module-$forgeVersion.jar")
val forgeDesktopJar = File(forgeDir, "forge-gui-desktop/target/forge-gui-desktop-$forgeVersion-jar-with-dependencies.jar")

/** 0.2.0 -> 200 (major*10000 + minor*100 + patch), plan 4. */
fun versionCodeOf(v: String): Int {
    val p = v.substringBefore('-').split('.').map { it.toIntOrNull() ?: 0 } + listOf(0, 0, 0)
    return p[0] * 10000 + p[1] * 100 + p[2]
}

// fork: its own key and file, never the original author's
val signingProps = File(System.getProperty("user.home"), ".proliferate-release/android-signing-wack.properties")

/** 2026-12-17: -Pfriends=true = the friends build (online play on); anything else = the public build. */
// fork: on unless -Pfriends=false: this version is for playing with friends
val friends: Boolean = (findProperty("friends") as String?)?.trim()?.lowercase() !in setOf("false", "off", "no", "0")

android {
    namespace = "app.proliferate"
    compileSdk = 36
    buildToolsVersion = "36.0.0"   // the SDK set in docs/ANDROID-PLAN.md 5.1 (AGP would fetch its own default otherwise)

    defaultConfig {
        applicationId = "app.proliferate.wack"   // fork: its own app, beside the original's
        minSdk = 26
        targetSdk = 36
        versionCode = versionCodeOf(appVersionText)
        versionName = appVersionText
        buildConfigField("boolean", "ONLINE", friends.toString())   // 2026-12-17: the friends build (MainActivity: invite links)
        ndk { abiFilters += listOf("arm64-v8a", "armeabi-v7a", "x86_64") }   // fork: phones, and a test phone on a PC (WebRTC is native)
        manifestPlaceholders["onlineLinks"] = friends.toString()      // AndroidManifest.xml: the invite-link alias
    }

    signingConfigs {
        if (signingProps.isFile) {
            create("release") {
                val p = Properties()
                signingProps.inputStream().use { p.load(it) }
                storeFile = File(p.getProperty("storeFile"))
                storePassword = p.getProperty("storePassword")
                keyAlias = p.getProperty("keyAlias")
                keyPassword = p.getProperty("keyPassword")
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = false   // v1: no R8 (Forge uses reflection; see proguard-rules.pro for later)
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            if (signingProps.isFile) signingConfig = signingConfigs.getByName("release")
        }
    }

    buildFeatures {
        buildConfig = true
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
        isCoreLibraryDesugaringEnabled = true
    }

    androidResources {
        noCompress += listOf("zip")   // forge-res.zip / web.zip are zips already; stored = Unpacker can size them
    }

    packaging {
        resources {
            excludes += listOf(
                "META-INF/*.SF", "META-INF/*.DSA", "META-INF/*.RSA", "META-INF/INDEX.LIST", "META-INF/DEPENDENCIES",
                "META-INF/LICENSE*", "META-INF/NOTICE*", "META-INF/*.md", "META-INF/io.netty.versions.properties",
                "META-INF/versions/**", "META-INF/maven/**", "META-INF/native-image/**", "META-INF/proguard/**",
                "**/module-info.class", "license/**", "about.html",
            )
            // META-INF/services/** stays: tinylog and slf4j find their implementations through it
        }
    }

    lint {
        abortOnError = false
        checkReleaseBuilds = false
    }
}

// 2026-12-17: the friends build's APK has its own name (Proliferate-<version>-android-friends.apk; debug: ...-debug.apk),
// so it is never mistaken for the public one. The public build keeps AGP's usual name (app-release.apk).
if (friends) {
    @Suppress("DEPRECATION")
    android.applicationVariants.all {
        val debugSuffix = if (buildType.name == "release") "" else "-" + buildType.name
        outputs.all {
            (this as com.android.build.gradle.internal.api.BaseVariantOutputImpl).outputFileName =
                "Proliferate-WACK-$appVersionText-android$debugSuffix.apk"
        }
    }
}

// ---------------------------------------------------------------------------------------------------- the bridge

val bridgeClasses = layout.buildDirectory.dir("bridge/classes")
val compileBridge = tasks.register<JavaCompile>("compileBridge") {
    description = "Compiles bridge/src for the app (without the desktop-only command-line tools)."
    source = fileTree(File(repo, "bridge/src")) {
        include("**/*.java")
        // ProliferateMain is in: Notices, AppUpdate and TesterServer use its small helpers (diskFull, cannotWriteText)
        exclude("mtgar/bridge/ScriptedGame.java",
            "mtgar/bridge/SnapshotGame.java", "mtgar/bridge/Client.java",
            "mtgar/bridge/DesktopRtc.java")   // fork: the PC's WebRTC library; the phone has AndroidRtc
    }
    // the desktop jar only to compile (LiveGame names forge.GuiDesktop, never used on the phone: Platform.setForgeGui)
    classpath = files(forgeDesktopJar)
    destinationDirectory.set(bridgeClasses)
    sourceCompatibility = "17"
    targetCompatibility = "17"
    options.encoding = "UTF-8"
    options.release.set(17)
    options.compilerArgs.add("-nowarn")
    doFirst {
        if (!forgeDesktopJar.isFile) throw GradleException("Forge is not built: run java bridge/Launcher.java setup first")
    }
}

val bridgeJar = tasks.register<Jar>("bridgeJar") {
    description = "bridge.jar with version.txt and release.properties inside (as tools/package-app.ps1)."
    dependsOn(compileBridge)
    from(bridgeClasses)
    from(File(repo, "version.txt")) { into("mtgar/bridge") }
    from(File(repo, "release.properties")) {
        into("mtgar/bridge")
        // 2026-12-17: the build flavour (Release.onlineEnabled): online=on only with -Pfriends=true
        val flag = if (friends) "online=on" else "online=off"
        filter { line: String -> if (Regex("^\\s*online\\s*=.*").matches(line)) flag else line }
    }
    inputs.property("friends", friends)
    archiveFileName.set("bridge.jar")
    destinationDirectory.set(layout.buildDirectory.dir("bridge"))
    isPreserveFileTimestamps = false
    isReproducibleFileOrder = true
}

// ---------------------------------------------------------------------------------------------------- Forge patches

// R22 artsweep: Forge sources fixed for Android (calls a phone does not have, e.g. Matcher.replaceAll(Function), API 34)
// are compiled here and replace their classes in forge-game's jar for the APK. The PC keeps Forge's jars; they get the
// same source at their next Forge build (the fix is the same behaviour on the PC).
// 0.7.0: none: the newest Forge has no such call any more (SacrificeEffect was fixed there)
val forgePatchSources = listOf<String>()
val compileForgePatches = tasks.register<JavaCompile>("compileForgePatches") {
    description = "Compiles the Forge sources patched for Android (R22 artsweep)."
    source = files(forgePatchSources.map { File(forgeDir, it) }).asFileTree
    classpath = files(forgeDesktopJar)
    destinationDirectory.set(layout.buildDirectory.dir("forge-patches/classes"))
    sourceCompatibility = "17"
    targetCompatibility = "17"
    options.encoding = "UTF-8"
    options.release.set(17)
    options.compilerArgs.add("-nowarn")
}
val forgeGamePatched = tasks.register<Jar>("forgeGamePatched") {
    description = "forge-game's jar with the classes of forgePatchSources replaced (R22 artsweep)."
    dependsOn(compileForgePatches)
    from(zipTree(forgeJar("forge-game"))) {
        for (src in forgePatchSources) {
            val cls = src.substringAfter("/src/main/java/").removeSuffix(".java")
            exclude("$cls.class", "$cls\$*.class")
        }
    }
    from(compileForgePatches.flatMap { it.destinationDirectory })
    archiveFileName.set("forge-game-patched.jar")
    destinationDirectory.set(layout.buildDirectory.dir("forge-patches"))
    isPreserveFileTimestamps = false
    isReproducibleFileOrder = true
}

// fork, 0.7.0: a method reference like mapToLong(Pair<Integer, Integer>::getLeft) works on a PC (Integer, widened to long), but
// D8 casts the value to Long and the phone's game ends with a ClassCastException. javac and lint don't see it, so the
// build looks through Forge and the bridge and stops at one. (Use a lambda: p -> p.getLeft().)
val checkNumberRefs = tasks.register("checkNumberRefs") {
    description = "Stops the build at a method reference that D8 would give the wrong number type."
    dependsOn(bridgeJar, forgeGamePatched)
    val jars = files(bridgeJar.flatMap { it.archiveFile }, forgeGamePatched.flatMap { it.archiveFile },
        forgeJar("forge-core"), forgeJar("forge-ai"), forgeJar("forge-gui"))
    inputs.files(jars)
    val done = layout.buildDirectory.file("forge-patches/number-refs.txt")
    outputs.file(done)
    doLast {
        // looked at by hand: these maps hold Doubles
        val fine = setOf("forge/deck/DeckgenUtil prepareWeightedRandomizedCardPool", "forge/gamemodes/rogue/RogueCustomDeckGenerator getWeightedSynergyCards")
        val found = mutableListOf<String>()
        var seen = 0
        for (jar in jars) ZipFile(jar).use { z ->
            for (e in z.entries()) {
                if (!e.name.endsWith(".class") || e.name.startsWith("META-INF")) continue
                val cls = e.name.removeSuffix(".class")
                org.objectweb.asm.ClassReader(z.getInputStream(e).readBytes()).accept(object : org.objectweb.asm.ClassVisitor(org.objectweb.asm.Opcodes.ASM9) {
                    override fun visitMethod(a: Int, method: String, d: String, s: String?, x: Array<String>?) =
                        object : org.objectweb.asm.MethodVisitor(org.objectweb.asm.Opcodes.ASM9) {
                            override fun visitInvokeDynamicInsn(n: String, desc: String, boot: org.objectweb.asm.Handle, vararg g: Any) {
                                if (boot.owner != "java/lang/invoke/LambdaMetafactory") return
                                seen++
                                val wanted = (g[0] as org.objectweb.asm.Type).returnType.descriptor
                                val h = g[1] as org.objectweb.asm.Handle
                                val gives = org.objectweb.asm.Type.getReturnType(h.desc).descriptor
                                val box = mapOf("J" to "Ljava/lang/Long;", "D" to "Ljava/lang/Double;", "F" to "Ljava/lang/Float;")[wanted]
                                if (box != null && gives.startsWith("L") && gives != box && "$cls $method" !in fine)
                                    found += "$cls $method: ${h.owner}.${h.name}"
                            }
                        }
                }, org.objectweb.asm.ClassReader.SKIP_FRAMES or org.objectweb.asm.ClassReader.SKIP_DEBUG)
            }
        }
        if (seen < 1000) throw GradleException("checkNumberRefs saw only $seen lambdas: it no longer looks at the right files")
        if (found.isNotEmpty()) throw GradleException("Wrong number type on Android, use a lambda instead of the method reference:\n  " + found.joinToString("\n  "))
        done.get().asFile.writeText("$seen lambdas, none wrong\n")
    }
}
tasks.named("preBuild") { dependsOn(checkNumberRefs) }

// ---------------------------------------------------------------------------------------------------- the content

/** Packs the card database and the web app into assets (plan 3.5). Deterministic: same files = same zips = no re-unpack. */
abstract class PackContent : DefaultTask() {
    @get:InputDirectory @get:PathSensitive(PathSensitivity.RELATIVE) abstract val forgeRes: DirectoryProperty
    @get:InputDirectory @get:PathSensitive(PathSensitivity.RELATIVE) abstract val web: DirectoryProperty
    @get:InputFile @get:PathSensitive(PathSensitivity.NAME_ONLY) abstract val seedDeck: RegularFileProperty
    @get:InputFile @get:PathSensitive(PathSensitivity.NAME_ONLY) abstract val unusedRes: RegularFileProperty
    @get:Input abstract val appVersion: Property<String>
    @get:OutputDirectory abstract val outputDir: DirectoryProperty

    private val fixedTime = 1767225600000L   // 2026-01-01: fixed entry times

    @TaskAction
    fun pack() {
        val out = outputDir.get().asFile
        out.deleteRecursively()
        out.mkdirs()
        val res = forgeRes.get().asFile
        // as tools/package-app.ps1: no desktop music / Swing skins / card-name translations / this PC's card-update state;
        // also no Forge sounds (the web app has its own)
        val resZip = File(out, "forge-res.zip")
        // fork: Forge modes with no screen here (the same list as the desktop packages)
        val unused = unusedRes.get().asFile.readLines()
            .map { it.trim() }.filter { it.isNotEmpty() && !it.startsWith("#") }.map { "$it/" }
        zip(res, resZip) { rel ->
            val top = rel.substringBefore('/')
            val name = rel.substringAfterLast('/')
            !(top == "music" || top == "skins" || top == "sound" || rel.contains("/_cardsync/") || rel.startsWith("_cardsync/")
                || unused.any { rel.startsWith(it) } || name == "cardsync-check.json" || (top == "languages" && name.startsWith("cardnames-")))
        }
        val webZip = File(out, "web.zip")
        zip(web.get().asFile, webZip) { rel ->
            !(rel.startsWith("app/table/fixtures/") || rel.substringAfterLast('/') == "standalone.html"
                || rel.substringAfterLast('/') == "preview.html")
        }
        val seeds = File(out, "decks-seed")
        seeds.mkdirs()
        seedDeck.get().asFile.copyTo(File(seeds, seedDeck.get().asFile.name), overwrite = true)
        val md = MessageDigest.getInstance("SHA-256")
        for (f in listOf(resZip, webZip)) f.inputStream().use { i ->
            val buf = ByteArray(1 shl 16)
            while (true) { val k = i.read(buf); if (k < 0) break; md.update(buf, 0, k) }
        }
        val id = md.digest().joinToString("") { "%02x".format(it) }.substring(0, 32)
        File(out, "content.properties").writeText("# Proliferate: what the APK carries (Unpacker compares it with files/.content)\n"
            + "version=${appVersion.get()}\nid=$id\nforgeRes=${resZip.length()}\nweb=${webZip.length()}\n")
        logger.lifecycle("packContent: forge-res.zip ${resZip.length() / 1024 / 1024} MB, web.zip ${webZip.length() / 1024 / 1024} MB, id $id")
    }

    private fun zip(dir: File, target: File, keep: (String) -> Boolean) {
        val files = dir.walkTopDown().filter { it.isFile }
            .map { it to it.relativeTo(dir).path.replace('\\', '/') }
            .filter { keep(it.second) }.sortedBy { it.second }.toList()
        ZipOutputStream(target.outputStream().buffered(1 shl 16)).use { z ->
            z.setLevel(6)
            for ((f, rel) in files) {
                val e = ZipEntry(rel)
                e.time = fixedTime
                val bytes = f.readBytes()
                if (rel.endsWith(".zip") || rel.endsWith(".mp3") || rel.endsWith(".ogg") || rel.endsWith(".png")
                    || rel.endsWith(".jpg") || rel.endsWith(".webp") || rel.endsWith(".woff2")) {
                    e.method = ZipEntry.STORED   // already compressed
                    e.size = bytes.size.toLong()
                    e.compressedSize = bytes.size.toLong()
                    e.crc = CRC32().also { it.update(bytes) }.value
                }
                z.putNextEntry(e)
                z.write(bytes)
                z.closeEntry()
            }
        }
    }
}

val packContent = tasks.register<PackContent>("packContent") {
    forgeRes.set(File(forgeDir, "forge-run/res"))
    web.set(File(repo, "bridge/web"))
    seedDeck.set(File(repo, "my-decks/example-mutant-menace.txt"))
    unusedRes.set(File(repo, "tools/unused-res.txt"))
    appVersion.set(appVersionText)
    outputDir.set(layout.buildDirectory.dir("generated/proliferate-assets"))
}

androidComponents {
    onVariants { v ->
        v.sources.assets?.addGeneratedSourceDirectory(packContent, PackContent::outputDir)
    }
}

// ---------------------------------------------------------------------------------------------------- dependencies

dependencies {
    implementation(files(layout.buildDirectory.file("bridge/bridge.jar")).builtBy(bridgeJar))
    implementation(files(forgeJar("forge-core"), forgeJar("forge-ai"), forgeJar("forge-gui")))
    implementation(files(layout.buildDirectory.file("forge-patches/forge-game-patched.jar")).builtBy(forgeGamePatched))   // R22 artsweep
    // Forge's own dependencies (engine/forge/*/pom.xml), same versions
    implementation("com.google.guava:guava:33.3.1-android")
    implementation("org.apache.commons:commons-lang3:3.18.0")
    implementation("org.apache.commons:commons-text:1.12.0")
    implementation("org.apache.commons:commons-math3:3.6.1")
    implementation("com.apptasticsoftware:rssreader:3.8.2")
    implementation("org.tinylog:slf4j-tinylog:2.7.0")
    implementation("org.tinylog:tinylog-impl:2.7.0")
    implementation("io.sentry:sentry:8.21.1")
    implementation("org.jgrapht:jgrapht-core:1.5.2")
    implementation("xmlpull:xmlpull:1.1.3.4a")
    implementation("com.thoughtworks.xstream:xstream:1.4.21") { exclude(group = "xmlpull") }
    implementation("at.yawk.lz4:lz4-java:1.10.2")
    implementation("com.google.code.gson:gson:2.13.2")
    // Netty: only the modules the bridge uses (HTTP, WebSocket, TLS client), not netty-all with its native transports
    implementation("io.netty:netty-codec-http:4.1.115.Final")
    implementation("io.netty:netty-handler:4.1.115.Final")
    // fork: direct connections between friends (AndroidRtc): Google's WebRTC, built by github.com/webrtc-sdk (BSD-3)
    implementation("io.github.webrtc-sdk:android:150.7871.10")
    coreLibraryDesugaring("com.android.tools:desugar_jdk_libs_nio:2.1.5")
}
