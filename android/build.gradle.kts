plugins {
    id("com.android.application") version "8.5.2" apply false
    id("com.android.library") version "8.5.2" apply false
    id("org.jetbrains.kotlin.android") version "1.9.24" apply false
    id("org.jetbrains.kotlin.jvm") version "1.9.24" apply false
}

// ---- Version: from -PbeamVersion=1.2.3 (CI passes the tag), else the VERSION file. ----
val beamVersion: String = ((findProperty("beamVersion") as String?)
    ?: rootDir.resolve("../VERSION").readText()).trim().removePrefix("v")
require(Regex("""\d+\.\d+\.\d+""").matches(beamVersion)) { "version must look like 1.2.3, got '$beamVersion'" }
val (vMaj, vMin, vPat) = beamVersion.split(".").map { it.toInt() }
extra["beamVersionName"] = beamVersion
// 1.2.3 -> 10203. Must grow with every release or Android refuses the update.
extra["beamVersionCode"] = vMaj * 10000 + vMin * 100 + vPat

// ---- Release signing key ----
// Same key for every build, so new versions install over old ones.
// Found in this order:
//   1. environment: BEAM_KEYSTORE (file), BEAM_KEYSTORE_PASSWORD, BEAM_KEY_ALIAS, BEAM_KEY_PASSWORD  (CI)
//   2. ~/.beam-signing/keystore.properties  (this Mac), or the file named by BEAM_KEYSTORE_PROPERTIES
// Without either, builds fall back to the normal debug key (fine for development, not for releases).
val signingProps = java.util.Properties().apply {
    val env = System.getenv()
    if (env["BEAM_KEYSTORE"] != null) {
        setProperty("storeFile", env["BEAM_KEYSTORE"])
        setProperty("storePassword", env["BEAM_KEYSTORE_PASSWORD"] ?: "")
        setProperty("keyAlias", env["BEAM_KEY_ALIAS"] ?: "beam")
        setProperty("keyPassword", env["BEAM_KEY_PASSWORD"] ?: env["BEAM_KEYSTORE_PASSWORD"] ?: "")
    } else {
        val f = file(env["BEAM_KEYSTORE_PROPERTIES"] ?: "${System.getProperty("user.home")}/.beam-signing/keystore.properties")
        if (f.exists()) f.inputStream().use { load(it) }
    }
}
extra["beamSigning"] = signingProps.takeIf { it.getProperty("storeFile")?.let { p -> file(p).exists() } == true }
