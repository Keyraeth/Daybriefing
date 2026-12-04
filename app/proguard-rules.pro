# Regole R8 di Daybriefing (versioni release e staging).
# La maggior parte delle librerie porta già le sue regole (Room, WorkManager, kotlinx.serialization, Compose, Coil...).

# Readability4J usa SLF4J solo per i log: le classi di logging non servono nell'app.
-dontwarn org.slf4j.**
# jsoup: parti opzionali (re2j) non usate.
-dontwarn com.google.re2j.**

# Modelli del backup e del disegno delle note (JSON): i nomi dei campi devono restare quelli del file.
-keepclassmembers @kotlinx.serialization.Serializable class it.daybriefing.app.** {
    *** Companion;
    *** INSTANCE;
    kotlinx.serialization.KSerializer serializer(...);
}

# Widget: Glance riconosce il tipo di widget dal nome della sua classe (GlanceAppWidgetManager.getGlanceIds). Senza
# questa regola R8 fondeva quattro widget in una classe sola e il widget delle Medicine finiva al posto di Spese,
# Scadenze e Nota fissata (revisione del 18/11/2026, punto 26). Le classi restano separate e con il loro nome.
-keep class * extends androidx.glance.appwidget.GlanceAppWidget

# Voci naturali (sherpa-onnx, 26/11/2026): il codice nativo legge i campi delle classi di configurazione per nome e
# crea GeneratedAudio da sé. Se R8 li rinomina o li toglie, il motore si blocca.
-keep class com.k2fsa.sherpa.onnx.** { *; }
