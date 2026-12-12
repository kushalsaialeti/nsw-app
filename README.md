# NSW app – Navyasree Software

Offline photo-to-embroidery for Android. Pick any photo (a person, a couple,
a family, a pet, anything) and NSW turns it into a colour photo-stitch
embroidery design, then saves for every picture:

- machine files: **DST** (Tajima and most commercial machines), **EXP** (Melco), **PES** (Brother / Baby Lock)
- a **PDF production worksheet**: preview, machine data, stop sequence with thread swatches, and a colour film page per six stops
- a thread-shaded **PNG preview**

Everything runs on the phone. The app has no internet permission, so photos never leave the device.

## Install on your phone

1. On the phone, open the repo's **Releases** page and download `NSW-app.apk` from the latest release.
2. Open the file. Android asks to allow installs from your browser or file manager once; allow it.
3. Open **NSW app**.

Works on Android 8.0 and newer. Tested setup: 6 GB RAM phones; the app needs about 60 MB of storage plus a few MB per design.

## Use it

1. **Pick photo** (or share a photo to NSW from the gallery).
2. Set the **width** in mm (height follows the photo), **thread colours** (19 is a good default for portraits), **density** and the background options.
3. Tap **Convert to embroidery**. A 40 cm design takes a few seconds to under a minute depending on the phone.
4. Tap the picture to switch between the photo and the stitched preview.
5. **Save all to folder** (pick Download or a USB stick once; NSW remembers it), or share the DST / PDF directly.

**Batch** converts up to 30 photos with the same settings, each into its own folder.

### Tips for the best result

- Faces should fill a good part of the photo. Crop away empty space first if needed.
- Keep **Remove background** on for people: the background becomes one plain light thread, like premium studio photo stitch.
- For small designs (under 15 cm) use fewer colours (10–14) and **Light** density.
- Always sew a test piece on the same fabric and stabiliser before a customer job.

## How the conversion works

| Step | What happens |
|---|---|
| Cut-out | ML Kit's bundled selfie segmenter finds the people; a guided filter snaps the rough mask to hair and shoulder edges |
| Colours | k-means in CIELAB picks the thread colours; skin tones and fine detail get extra weight |
| Layers | each pixel is a blend of its two nearest threads: the lighter is sewn as a full base, the darker on top at a density equal to its share |
| Stitches | tatami fill rows at different angles per colour, brick-offset penetrations, ordered dithering for partial density |
| Path | rows are linked into back-and-forth chains; chains are sewn nearest-first; moves hide under areas a darker thread covers later, so few trims are needed |
| Output | DST / EXP / PES writers, PDF worksheet, preview |

On the test wedding photo at 400 mm with 19 colours: about 290,000 stitches and about 500 trims. The Wilcom reference design of the same photo has 436,000 stitches and 404 trims.

## Repo layout

| Folder | What it is |
|---|---|
| `engine/` | Pure-Java conversion engine, no Android dependencies, so it runs on a PC too |
| `desktop/` | Command-line tool around the engine for testing and tuning on a computer |
| `app/` | The Android app (NSW app) |
| `scripts/` | Build helper and the emulator smoke test |

## Build

- Engine + desktop tool: `scripts/build-desktop.sh` (JDK 17+ only), then
  `java -cp build/desktop com.navyasree.nsw.desktop.Main photo.jpg outDir [mask.png|-] [widthMm] [colors]`.
  Any setting can be overridden with `-Dnsw.<name>=<value>`, e.g. `-Dnsw.rowSpacingMm=0.24`.
- Android APK: GitHub Actions builds it on every push, tests it on an Android emulator, and publishes it as a release from `main`.
  Locally: open the folder in Android Studio.

The APK is signed with a fixed debug-style key in `app/nsw-debug.keystore`, so each new build installs over the last one.
For a Play Store release, use a private key passed through the `NSW_KEYSTORE*` environment variables instead.

PES encoding details follow the open-source pyembroidery project (MIT licence).
