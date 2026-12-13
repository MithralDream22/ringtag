# RingTag

A personal Android app (Android 11+, built for an Honor X8a on Android 14 / MagicOS 8) that
replaces the OEM sound apps and adds a music-tag editor.

## Mission

### Not theft
RingTag stands on free software written by other people, and it gives back on the same terms.
Everything here is public and free to reuse, the people whose work makes it possible are credited
below, and their donation pages are linked wherever they have one. We take no glory for ourselves.

### Not plagiarism
Every project is published under the most permissive license its components allow. RingTag's own
code is MIT-licensed (see `LICENSE`). The libraries it uses keep their own licenses: jaudiotagger
stays LGPL-2.1, and the Android and Kotlin libraries stay Apache-2.0.

### Why bother
For decades FOSS has had a severe ergonomics problem: solid code behind interfaces that don't
respect the user's time or intelligence. Gardiner Bryant's
[Hammers Without Handles](https://gardinerbryant.com/hammers-without-handles-linux-ux-sucks/)
says it better than we can. Free software can compete with the best proprietary software once its
interfaces are designed with purpose, instead of resembling the controls of a German WW1 nuclear
submarine. RingTag is a small attempt at that: two jobs, done in as few taps as possible.

### Credits

| Project | Author(s) | License | Support / donate |
|---|---|---|---|
| [jaudiotagger](https://bitbucket.org/ijabz/jaudiotagger) | Paul Taylor (JThink) and contributors | LGPL-2.1 | [jthink.net](https://www.jthink.net/jaudiotagger/) |
| [Jetpack Compose, AndroidX, Material 3](https://developer.android.com/jetpack) | Google and the Android Open Source Project | Apache-2.0 | — |
| [Material icons](https://fonts.google.com/icons) | Google | Apache-2.0 | — |
| [Kotlin](https://kotlinlang.org) and [kotlinx.coroutines](https://github.com/Kotlin/kotlinx.coroutines) | JetBrains and contributors | Apache-2.0 | — |

## What it does

**Sounds tab**
- Set the default **phone ringtone**, **notification sound** and **alarm sound**.
- Optional **SIM 2 ringtone** slot (Advanced → "Separate SIM 2 ringtone").
- Pick from built-in sounds, any audio file on the phone, or **Add file**, which copies a file
  into `Ringtones/`, `Notifications/` or `Alarms/` so the system can always play it.
- Tap a sound to preview it.

**System sound picker replacement**
RingTag handles `android.intent.action.RINGTONE_PICKER`. When another app asks for a sound
(Clock alarms, Messages, per-app notification categories in Settings, Contacts), Android opens
RingTag's picker. If Android asks which app to use, pick RingTag and choose "Always".

**Contacts tab**: give a contact its own ringtone, or reset it to the default.

**Tags tab** (title, artist, album, album artist, genre, year, track/disc numbers, composer,
comment, cover art)
- Browse by **Albums / Artists / Folders / Songs**. Tap an album to edit all its tracks at once,
  or long-press to select any set of files.
- In batch edits, fields that differ show "(various)". Leave them empty to keep each file's own
  value, type a value to set it on every file, or tap the sweep icon to clear it everywhere.
- Suggestions from your library appear while you type artist, album or genre names.
- Tools: **Number tracks 1–N**, **From filename** (for example `%track% - %artist% - %title%`)
  and **Capitalize**.
- Cover art: choose an image (anything larger than 1200 px is shrunk), or remove it.
- Formats: MP3, FLAC, OGG Vorbis, M4A/MP4, WAV, AIFF, WMA, DSF. Opus isn't supported.
- Android asks once per save for permission to modify the files. Each file is edited in a
  private copy and checked before it replaces the original.

## Building

This repo builds itself on GitHub Actions. There is no local build setup.

1. Push this folder to a GitHub repository (private is fine).
2. The **Build APK** workflow runs on every push. When it finishes:
   - pushes to `main`/`master` publish a release named **latest** with `RingTag.apk` attached
     (the easiest download from the phone), and
   - every run also uploads the APK as a workflow artifact.
3. You can also run it by hand: Actions → Build APK → Run workflow.

Every build is signed with the same key (`keystore/debug.keystore`), so a new APK installs as
an update over the old one. That key is only for personal sideloading: since it's public, only install RingTag builds
from your own repo's releases.

To build in Android Studio instead, open the folder. Studio offers to add the Gradle wrapper
(Gradle 8.11.1).

## First run on the phone

1. Install `RingTag.apk` (allow your browser or file manager to install unknown apps).
2. **Sounds** tab → **Grant permission** → turn on "Modify system settings" for RingTag.
   If MagicOS hides that screen, run this from a computer instead:
   `adb shell appops set app.ringtag WRITE_SETTINGS allow`
3. The Tags tab and the "All audio files" list ask for audio access the first time you open
   them. The Contacts tab asks for contacts access.

## SIM 2 ringtone

Android doesn't have a standard setting for a second SIM's ringtone. Honor/Huawei phones keep it
in an OEM key, normally `ringtone2`. Advanced → **Scan** lists the sound-related settings your
phone has, and you can tap one to use it. Android usually blocks apps from writing OEM keys. If
that happens, RingTag shows a ready-to-copy ADB command for the sound you picked, for example:

```
adb shell "settings put system ringtone2 'content://media/external/audio/media/1234'"
```

## Code layout

```
app/src/main/java/app/ringtag/
  MainActivity.kt          tabs, overlays, snackbar
  PickerActivity.kt        RINGTONE_PICKER replacement
  Prefs.kt
  sound/                   SoundRepository (MediaStore + Settings), picker UI, preview player
  contacts/                per-contact ringtones
  tags/                    TagEngine (jaudiotagger), view model, library + editor UI
  ui/                      Sounds screen, Advanced screen, theme
```

See **Credits** above for the libraries used.
