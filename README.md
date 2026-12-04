# Daybriefing

**Your day in a few seconds.** An Android app that gathers in one screen what matters today: weather, news,
habits and to-dos, deadlines and birthdays, medicines, mood, expenses, parcels, the shopping list and more.

- **Free, no ads, no in-app purchases.** Every feature is for everyone.
- **Your data stays on your phone.** There is no Daybriefing server: everything is saved on the device. The optional
  Sharing with other people (up to 4) goes through Firebase and only for what you choose to share.
- Made for Italy, Europe and the rest of the world: couriers, shops, currencies and sources from many countries.
- Italian and English.

Android 8.0 or newer.

## Download

- **Google Play**: coming soon.
- **APK**: on the [Releases](../../releases) page, when the first version is ready.
- **F-Droid**: a version for F-Droid will come if many people ask for it. It needs a separate version of the app
  without Google services (so without Sharing, Drive backup, code scanning and receipt reading from photos).

## Support Daybriefing

Daybriefing is made by one person, in their spare time. If you find it useful you can support it with a donation:

- [GitHub Sponsors](https://github.com/sponsors/Keyraeth)
- [Liberapay](https://liberapay.com/Keyraeth)
- [Ko-fi](https://ko-fi.com/keyraeth)

A donation unlocks nothing: every feature is already for everyone. It helps cover the real costs (the Google Play
registration and, if Sharing grows, the Firebase server) and gives the app more time.

## Problems and ideas

Open an [issue](../../issues). For anything else: daybriefingSupport@gmail.com.

## Building it

You need JDK 17 and the Android SDK (compileSdk 36).

1. Create your own Firebase project with an Android app for the package `it.daybriefing.app`, turn on Anonymous
   sign-in and Cloud Firestore, publish the rules in `firestore.rules` and put your `google-services.json` in
   `app/`. Without it the build stops. The file is personal and is never committed.
2. Build: `./gradlew assemblePlayDebug` or `./gradlew assembleGithubDebug`.

There are two versions from the same code: **play** (for Google Play, without donation links, as Google Play
rules require) and **github** (with the donation buttons). The differences are `BuildConfig.DONATIONS` and the
donation texts in `app/src/github/res` (empty in `app/src/play/res`).

The natural voices for reading aloud use [sherpa-onnx](https://github.com/k2-fsa/sherpa-onnx), downloaded during the
build with a checksum check.

## License

Copyright (C) 2026 Manuel Benini

Daybriefing is free software: you can redistribute it and/or modify it under the terms of the GNU General Public
License as published by the Free Software Foundation, either version 3 of the License, or (at your option) any later
version. See [LICENSE](LICENSE).

**Additional permission** under GNU GPL version 3 section 7: if you modify this program, or any covered work, by
linking or combining it with Google Play services, Firebase or ML Kit (or modified versions of those libraries),
containing parts covered by the terms of their own licenses, the licensors of this program grant you additional
permission to convey the resulting work.

The libraries used and their licenses are listed in the app, under *Settings › About and privacy*. The ad and tracker
block lists (EasyList, EasyPrivacy, EasyList Italy) are distributed under GPLv3 / CC BY-SA 3.0; the CMU Pronouncing
Dictionary under its own BSD-style license.

---

## In italiano

**Il tuo giorno in pochi secondi.** Un'app Android che raccoglie in una schermata quello che conta oggi: meteo,
notizie, abitudini e cose da fare, scadenze e compleanni, medicine, umore, spese, spedizioni, lista della spesa e
altro.

- **Gratis, senza pubblicità e senza acquisti nell'app.** Tutte le funzioni sono per tutti.
- **I tuoi dati restano sul telefono.** Non c'è un server di Daybriefing. La Condivisione con altre persone (fino a
  4), se la usi, passa da Firebase e solo per ciò che scegli di condividere.
- **Scaricarla**: Google Play a breve; l'APK nella pagina [Releases](../../releases) quando la prima versione sarà
  pronta. La versione per F-Droid arriverà se ci sarà tanta richiesta.
- **Sostenerla**: con una donazione su [GitHub Sponsors](https://github.com/sponsors/Keyraeth),
  [Liberapay](https://liberapay.com/Keyraeth) o [Ko-fi](https://ko-fi.com/keyraeth). Non sblocca niente:
  tutte le funzioni sono già per tutti.
- **Problemi e idee**: apri una [issue](../../issues), oppure scrivi a daybriefingSupport@gmail.com.
- **Licenza**: GNU GPL versione 3 o successiva, con il permesso aggiuntivo per le librerie di Google descritto sopra.
