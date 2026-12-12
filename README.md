# NSW app – Navyasree Software

Offline photo-to-embroidery for Android. Pick any photo (a person, a group,
anything), and NSW turns it into a photo-stitch embroidery design and saves:

- machine files: **DST** (Tajima and most commercial machines), EXP (Melco), PES (Brother / Baby Lock)
- a **PDF production worksheet** with stop sequence and colour film
- a thread-shaded **PNG preview**

Everything runs on the phone. The app has no internet permission.

## Layout

| Folder | What it is |
|---|---|
| `engine/` | Pure-Java conversion engine (no Android dependencies, so it is tested on a PC too) |
| `desktop/` | Command-line tool around the engine for testing on a computer |
| `app/` | The Android app (NSW app) |
| `scripts/` | Build and test helpers |

## Build

- Engine + desktop tool: `scripts/build-desktop.sh` (needs JDK 17+ only)
- Android APK: built by GitHub Actions on every push (`.github/workflows/android.yml`),
  or locally with Android Studio.
