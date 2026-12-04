import org.jetbrains.kotlin.gradle.dsl.JvmTarget
import java.net.URI
import java.security.MessageDigest
import java.util.zip.ZipFile

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
    id("org.jetbrains.kotlin.plugin.serialization")
    id("com.google.devtools.ksp")
    id("com.google.gms.google-services")
}

ksp {
    // Lo schema del database viene salvato nel progetto: servirà per le migrazioni future.
    arg("room.schemaLocation", "$projectDir/schemas")
}

android {
    namespace = "it.daybriefing.app"
    compileSdk = 36

    defaultConfig {
        applicationId = "it.daybriefing.app"
        // Android 8.0 (API 26) e successivi: java.time e i canali di notifica sono disponibili da qui.
        // Le funzioni più recenti (colori dinamici, Live Updates...) si attivano solo dove esistono.
        minSdk = 26
        targetSdk = 36
        versionCode = 1
        versionName = "0.1.0"
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    // I test delle migrazioni leggono gli schemi esportati del database.
    sourceSets.getByName("androidTest").assets.srcDir("$projectDir/schemas")

    // Solo italiano e inglese: le traduzioni delle librerie in altre lingue non entrano nell'APK.
    androidResources {
        localeFilters += listOf("it", "en")
    }

    buildTypes {
        release {
            // R8: elimina il codice non usato (icone, parti di librerie), ottimizza e accorcia i nomi.
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
        }
        // Da provare sul telefono: ottimizzata come quella del Play Store, ma firmata con la chiave di test
        // (si installa sopra la versione di debug senza perdere i dati e Google Drive continua a funzionare).
        create("staging") {
            initWith(getByName("release"))
            signingConfig = signingConfigs.getByName("debug")
            matchingFallbacks += listOf("release")
        }
    }

    // Due versioni dallo stesso codice (fase 2 dell'app gratis, scelta dell'utente del 02/12/2026): Google Play rifiuta i
    // link alle donazioni dei privati, quindi la versione «play» dice solo che si può sostenere l'app altrove e invita
    // alla recensione; la versione «github» (APK su GitHub, F-Droid se arriva) ha i pulsanti per donare e l'invito
    // mensile. Stesso pacchetto: i dati e il backup sono gli stessi.
    flavorDimensions += "versione"
    productFlavors {
        create("play") {
            dimension = "versione"
            buildConfigField("boolean", "DONATIONS", "false")
        }
        create("github") {
            dimension = "versione"
            buildConfigField("boolean", "DONATIONS", "true")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }
}

// Voci naturali della lettura ad alta voce (26/11/2026, per tutti dal 02/12/2026): motore sherpa-onnx (Apache 2.0) con ONNX Runtime
// (MIT). È codice nativo (eccezione decisa dall'utente il 26/11/2026): i file .so pesano quasi 80 MB e non stanno nel
// progetto. Alla prima compilazione si scarica il pacchetto ufficiale da GitHub, si controlla la sua impronta SHA-256
// e si tiene nella cartella di Gradle; poi se ne prendono solo il codice Kotlin e le due librerie del motore (senza
// espeak-ng né le interfacce C/C++ che l'app non usa) per i telefoni ARM a 64 e 32 bit e per gli emulatori x86_64.
val sherpaVersion = "2.0.3"
val sherpaSha256 = "4c766e2e74c9d33d595338c21fe3b305c73ba45d47e96a235675c33142a2ec50"
val sherpaOut = layout.buildDirectory.dir("sherpa-onnx").get().asFile
val sherpaAbis = listOf("arm64-v8a", "armeabi-v7a", "x86_64")
val sherpaLibs = listOf("libonnxruntime.so", "libsherpa-onnx-jni.so")

val prepareSherpaOnnx by tasks.registering {
    description = "Scarica sherpa-onnx $sherpaVersion (controllo SHA-256) e ne estrae classi e librerie native."
    val aar = File(gradle.gradleUserHomeDir, "caches/daybriefing/sherpa-onnx-$sherpaVersion.aar")
    inputs.property("sha256", sherpaSha256)
    inputs.property("abis", sherpaAbis)
    inputs.property("libs", sherpaLibs)
    outputs.dir(sherpaOut)
    doLast {
        fun sha256(file: File): String {
            val digest = MessageDigest.getInstance("SHA-256")
            file.inputStream().use { input ->
                val buffer = ByteArray(1 shl 16)
                while (true) {
                    val read = input.read(buffer)
                    if (read < 0) break
                    digest.update(buffer, 0, read)
                }
            }
            return digest.digest().joinToString("") { "%02x".format(it) }
        }
        if (!aar.isFile || sha256(aar) != sherpaSha256) {
            aar.parentFile.mkdirs()
            val part = File(aar.path + ".part")
            val url = "https://github.com/k2-fsa/sherpa-onnx/releases/download/v$sherpaVersion/sherpa-onnx-$sherpaVersion.aar"
            val connection = URI(url).toURL().openConnection().apply {
                // Una rete bloccata non deve lasciare la compilazione appesa.
                connectTimeout = 30_000
                readTimeout = 60_000
            }
            connection.getInputStream().use { input -> part.outputStream().use { input.copyTo(it) } }
            val got = sha256(part)
            if (got != sherpaSha256) {
                part.delete()
                throw GradleException("sherpa-onnx $sherpaVersion: impronta SHA-256 diversa da quella attesa ($got)")
            }
            aar.delete()
            check(part.renameTo(aar)) { "sherpa-onnx: impossibile salvare $aar" }
        }
        sherpaOut.deleteRecursively()
        ZipFile(aar).use { zip ->
            fun extract(entry: String, target: File) {
                val e = zip.getEntry(entry) ?: throw GradleException("sherpa-onnx: manca $entry nel pacchetto")
                target.parentFile.mkdirs()
                zip.getInputStream(e).use { input -> target.outputStream().use { input.copyTo(it) } }
            }
            extract("classes.jar", File(sherpaOut, "classes.jar"))
            for (abi in sherpaAbis) for (lib in sherpaLibs) extract("jni/$abi/$lib", File(sherpaOut, "jni/$abi/$lib"))
        }
    }
}

android.sourceSets.getByName("main").jniLibs.srcDir(File(sherpaOut, "jni"))
tasks.named("preBuild") { dependsOn(prepareSherpaOnnx) }

kotlin {
    compilerOptions {
        jvmTarget.set(JvmTarget.JVM_17)
    }
}

dependencies {
    val composeBom = platform("androidx.compose:compose-bom:2025.07.00")
    implementation(composeBom)
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.ui:ui-graphics")
    implementation("androidx.compose.foundation:foundation")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-extended")

    implementation("androidx.core:core-ktx:1.16.0")
    // Profilo di avvio (baseline-prof.txt): Android precompila il codice usato all'avvio → apertura più rapida.
    implementation("androidx.profileinstaller:profileinstaller:1.4.1")
    implementation("androidx.activity:activity-compose:1.10.1")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.9.2")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.9.2")

    implementation("androidx.datastore:datastore-preferences:1.1.7")
    implementation("org.jetbrains.kotlinx:kotlinx-serialization-json:1.9.0")

    implementation("androidx.work:work-runtime-ktx:2.10.2")
    // Apre gli articoli in una scheda del browser dentro l'app (Custom Tabs).
    implementation("androidx.browser:browser:1.8.0")
    // Widget per la schermata home (Jetpack Glance).
    implementation("androidx.glance:glance-appwidget:1.1.1")

    // Backup su Google Drive (cartella privata dell'app): autorizzazione con Google Identity.
    implementation("com.google.android.gms:play-services-auth:21.2.0")

    // Notizie dentro l'app: estrazione del testo (come la modalità lettura dei browser), immagini, WebView.
    implementation("net.dankito.readability4j:readability4j:1.0.8")
    implementation("org.jsoup:jsoup:1.18.1")
    implementation("io.coil-kt:coil-compose:2.7.0")
    // Note: editor di testo ricco (grassetto, colori, elenchi, collegamenti). Apache 2.0.
    implementation("com.mohamedrejeb.richeditor:richeditor-compose:1.0.0-rc13")
    implementation("androidx.webkit:webkit:1.12.1")
    // Blocco dell'app all'apertura: impronta, volto o PIN/sequenza del telefono (BiometricPrompt).
    implementation("androidx.biometric:biometric:1.1.0")

    // Condivisione tra persone: Firebase (accesso anonimo + Firestore, dati cifrati sul telefono prima di partire).
    implementation(platform("com.google.firebase:firebase-bom:34.0.0"))
    implementation("com.google.firebase:firebase-auth")
    implementation("com.google.firebase:firebase-firestore")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-play-services:1.10.2")
    // Inviti: lettura del QR con lo scanner di Google (nessun permesso della fotocamera) e creazione del QR (ZXing).
    implementation("com.google.android.gms:play-services-code-scanner:16.1.0")
    implementation("com.google.zxing:core:3.5.3")
    // Lista della spesa: lettura del testo degli scontrini sul telefono (ML Kit via Play Services, modello
    // scaricato dal sistema: l'APK non cresce e la foto non esce dal telefono).
    implementation("com.google.android.gms:play-services-mlkit-text-recognition:19.0.1")

    // Voci naturali: classi Kotlin di sherpa-onnx (estratte da prepareSherpaOnnx, qui sopra).
    implementation(files(File(sherpaOut, "classes.jar")).builtBy(prepareSherpaOnnx))

    implementation("androidx.room:room-runtime:2.7.2")
    implementation("androidx.room:room-ktx:2.7.2")
    ksp("androidx.room:room-compiler:2.7.2")

    testImplementation("junit:junit:4.13.2")
    // Solo per i test (non entra nell'app): tempo virtuale per provare flussi e coroutine. Stessa versione delle
    // coroutine già usate (kotlinx-coroutines-play-services).
    testImplementation("org.jetbrains.kotlinx:kotlinx-coroutines-test:1.10.2")
    androidTestImplementation("androidx.room:room-testing:2.7.2")
    androidTestImplementation("androidx.test:runner:1.6.2")
    androidTestImplementation("androidx.test.ext:junit:1.2.1")
    androidTestImplementation(composeBom)
    androidTestImplementation("androidx.compose.ui:ui-test-junit4")
    debugImplementation("androidx.compose.ui:ui-test-manifest")
}
