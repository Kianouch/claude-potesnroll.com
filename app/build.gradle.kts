import java.util.Properties

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

// ---------- Configuration du forum (forum.properties à la racine du dépôt) ----------
val forum = Properties().apply {
    rootProject.file("forum.properties").reader(Charsets.UTF_8).use { load(it) }
}
fun cfg(key: String, default: String = ""): String = (forum.getProperty(key) ?: default).trim()

val appName = cfg("app_name", "Mon forum")
val appId = cfg("application_id", "com.example.smfapp")
val forumUrl = cfg("forum_url").trimEnd('/') + "/"
val forumHost = uri(forumUrl).host ?: error("forum.properties : forum_url invalide")
val forumHosts = (listOf(forumHost) + cfg("extra_hosts").split(',')).map { it.trim().lowercase() }
    .filter { it.isNotEmpty() }.distinct()

fun rgb(hex: String): List<Int> {
    val h = hex.trim().removePrefix("#").takeLast(6)
    require(h.length == 6) { "forum.properties : couleur invalide « $hex » (attendu #RRGGBB)" }
    return listOf(0, 2, 4).map { h.substring(it, it + 2).toInt(16) }
}
/** Mélange deux couleurs : t = part de la seconde. */
fun mix(a: String, b: String, t: Double): String =
    "#" + rgb(a).zip(rgb(b)).joinToString("") { (x, y) -> "%02X".format((x + (y - x) * t).toInt()) }

val brand = cfg("color_brand", "#16202C")
val accent = cfg("color_accent", "#F28C28")
fun quoted(v: String) = "\"" + v.replace("\\", "\\\\").replace("\"", "\\\"") + "\""

// Fournis par GitHub Actions (voir .github/workflows/build.yml)
val ciVersionCode = System.getenv("VERSION_CODE")?.toIntOrNull() ?: 1
val ciVersionName = System.getenv("VERSION_NAME") ?: "1.0.0-dev"
val keystoreFile: String? = System.getenv("KEYSTORE_FILE")

// Push FCM : actif seulement si app/google-services.json est présent ET correspond à cette appli
val googleServices = file("google-services.json")
val hasGoogleServices = googleServices.exists() &&
    Regex("\"package_name\"\\s*:\\s*\"" + Regex.escape(appId) + "\"").containsMatchIn(googleServices.readText())
if (hasGoogleServices) {
    apply(plugin = "com.google.gms.google-services")
} else if (googleServices.exists()) {
    logger.warn("google-services.json ne correspond pas à $appId : push désactivé (voir docs/ADAPTER.md)")
}

android {
    namespace = "com.potesnroll.app"
    compileSdk = 35

    defaultConfig {
        applicationId = appId
        minSdk = 26
        targetSdk = 35
        versionCode = ciVersionCode
        versionName = ciVersionName
        buildConfigField("boolean", "PUSH_ENABLED", hasGoogleServices.toString())
        buildConfigField("String", "FORUM_URL", quoted(forumUrl))
        buildConfigField("String", "FORUM_HOSTS", quoted(forumHosts.joinToString(",")))
        buildConfigField("String", "GITHUB_REPO", quoted(cfg("github_repo")))
        buildConfigField("String", "UA_TAG", quoted(cfg("user_agent_tag", "SMFApp")))
        buildConfigField("String", "APK_NAME", quoted(cfg("apk_name", "forum")))
        buildConfigField("String", "TAGLINE", quoted(cfg("tagline", "Le forum, dans ta poche.")))

        resValue("string", "app_name", appName.replace("\\", "\\\\").replace("'", "\\'").replace("\"", "\\\""))
        // Couleurs dérivées des deux couleurs du forum
        resValue("color", "brand", brand)
        resValue("color", "brand_accent", accent)
        resValue("color", "accent_day", mix(accent, "#000000", 0.17))
        resValue("color", "accent_night", mix(accent, "#FFFFFF", 0.25))
        resValue("color", "on_accent_night", mix(accent, "#000000", 0.82))
        resValue("color", "indicator_day", mix("#FFFFFF", accent, 0.30))
        resValue("color", "indicator_night", mix("#14181C", accent, 0.30))

        // Liens du forum ouverts dans l'appli (domaine principal + un second éventuel)
        manifestPlaceholders["forumHost"] = forumHosts[0]
        manifestPlaceholders["forumHostAlt"] = forumHosts.getOrElse(1) { forumHosts[0] }
    }

    signingConfigs {
        create("release") {
            if (keystoreFile != null) {
                storeFile = file(keystoreFile)
                storePassword = System.getenv("KEYSTORE_PASSWORD")
                keyAlias = System.getenv("KEY_ALIAS") ?: cfg("key_alias", "release")
                keyPassword = System.getenv("KEY_PASSWORD") ?: System.getenv("KEYSTORE_PASSWORD")
            }
        }
    }

    buildTypes {
        release {
            // R8 : retire le code inutilisé des bibliothèques (APK plus légère)
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            signingConfig = if (keystoreFile != null) {
                signingConfigs.getByName("release")
            } else {
                signingConfigs.getByName("debug")
            }
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions {
        jvmTarget = "17"
    }
    buildFeatures {
        buildConfig = true
    }
}

dependencies {
    implementation("androidx.core:core-ktx:1.13.1")
    implementation("androidx.core:core-splashscreen:1.0.1")
    implementation("androidx.appcompat:appcompat:1.7.0")
    implementation("androidx.activity:activity-ktx:1.9.3")
    implementation("com.google.android.material:material:1.12.0")
    implementation("androidx.webkit:webkit:1.12.1")
    implementation("androidx.swiperefreshlayout:swiperefreshlayout:1.1.0")
    implementation("androidx.preference:preference-ktx:1.2.1")
    implementation("androidx.work:work-runtime-ktx:2.9.1")
    implementation("org.jsoup:jsoup:1.18.1")
    implementation("androidx.exifinterface:exifinterface:1.3.7")
    implementation(platform("com.google.firebase:firebase-bom:33.7.0"))
    implementation("com.google.firebase:firebase-messaging")
}
