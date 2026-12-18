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
2. Set the **width** in mm (height follows the photo), **density** and the background options. The number of thread colours is chosen automatically for each photo (4–24).
3. Tap **Convert to embroidery**. A 40 cm design takes a few seconds to under a minute depending on the phone.
4. Tap the picture to switch between the photo and the stitched preview.
5. **Save all to folder** (pick Download or a USB stick once; NSW remembers it), or share the DST / PDF directly.

**Batch** converts up to 30 photos with the same settings, each into its own folder.

### Tips for the best result

- Faces should fill a good part of the photo. Crop away empty space first if needed.
- Keep **Remove background** on for people: the background becomes one plain light thread, like premium studio photo stitch.
- For small designs (under 15 cm) use **Light** density.
- Always sew a test piece on the same fabric and stabiliser before a customer job.

## How the conversion works

| Step | What happens |
|---|---|
| Cut-out | a picture with a transparent background (cut-out PNG/WebP) is used as it is; otherwise ML Kit's bundled selfie segmenter finds the people; a guided filter snaps the mask to hair and shoulder edges, and leftover backdrop patches near the edge are removed by colour |
| Framing | the design is cropped to the people, like studio photo stitch |
| Enhance | shadows deepened, midtones lifted, clothes made more vivid, skin toned toward soft peach (thread makes skin look more orange than a photo) |
| Colours | k-means in CIELAB; the engine tries 4, 6, 8… threads and stops when the photo is reproduced within ΔE 5 (faces weighted 3×), capped at 24; the background thread is taken from the photo's own backdrop |
| Mosaic | the picture is dithered into threads on a 1 mm tile grid (0.5 mm on eyes, lips, jewellery), mixing only the 3 threads nearest each tile's colour |
| Layers | threads sewn light to dark; each layer's density is set so the visible mix matches the photo, corrected for thread width overlapping rows |
| Stitches | 1.8 mm stitches in rows at a different angle per thread, thinned in stitch-long segments for an irregular mosaic |
| Faces | found automatically; sharpened (dark features only), finer 0.5 mm tiles, 1.3 mm stitches, travel only where it cannot show |
| Path | rows linked into back-and-forth chains, sewn nearest-first; moves travel hidden under areas a darker thread covers later; if no straight hidden line exists, a hidden detour is searched on the grid before jumping |
| Output | DST / EXP / PES writers, PDF worksheet, preview |

### Versions on the test wedding photo (400 mm wide)

Scored with `tools/score.py`: colour error ΔE between the thread preview and the picture (lower is better), and detail similarity (higher is better).

| Version | Colour error (all / faces) | Detail (all / faces) | Threads | Stitches | Trims |
|---|---|---|---|---|---|
| v1.0 | 6.1 / 6.4 | 0.91 / 0.83 | 19 (set by hand) | 280k | 505 |
| v1.1 dithered layers, auto colours | 5.8 / 4.9 | 0.92 / 0.84 | 23 (auto) | 428k | 520 |
| v1.2 mosaic, enhance, tight crop | 4.7 / 5.1 | 0.89 / 0.83 | 24 (auto) | 345k | 653 |
| v1.3 cleaner faces, overlap correction | 4.2 / 4.5 | 0.90 / 0.83 | 23 (auto) | 334k | 542 |
| v1.4 face pass, routed travel | 4.3 / 5.0 ¹ | 0.89 / 0.81 ¹ | 22 (auto) | 344k | 744 |
| v1.5 Wilcom-matched colours, whiter whites, no stray lines | see ² | 0.90 / 0.84 ² | 23 (auto) | 353k | 663 |
| v1.6 faces back to the gentle v1.4 look, clothes keep v1.5 colours | face 4.9 ² | 0.90 / 0.86 ² | 23 (auto) | 348k | 672 |
| v1.7 texture pass (jasmine, brocade), kurta and leaves matched to Wilcom | face 4.9 ² | 0.88 / 0.87 ² | 23 (auto) | 351k | 703 |
| v1.8 eyes/brows/lips found and stitched finest, smoother skin with own skin shades, gaps closed (bare fabric 1.3% → 0.6%) | 6.2 / 5.1 ² | 0.90 / 0.86 ² | 30 (auto) | 431k | 1009 |
| v1.9 own threads for lips, eyes and bindis; lips stay red, teeth white, eyes outlined | 6.1 / 5.1 ² | 0.90 / 0.85 ² | 34 (auto) | 442k | 1179 |
| v1.10 faces no longer lose patches to the backdrop clean-up (light skin, stubble, ears and hair line are protected); no long stray lines across the background fill | – | – | – | – | +10% ³ |
| v1.11 cut-out PNGs use their own transparency (no dark blobs, white backdrop stays white), small photos enlarged smoothly, no pale stripes on faces, pale shirts keep their colour, cleaner worksheet preview | – | – | – | – | – |
| v1.12 small scraps of a thread that sit far from the rest of that thread, or next to a near-identical thread, are sewn in the neighbouring thread instead (about 7% fewer trims on test photos); no stitches under 0.3 mm in DST, EXP or PES files (points are put on the files' 0.1 mm grid before short stitches are dropped) | – | – | – | – | about −7% ⁴ |

`tools/compare_with_reference.py` aligns the Wilcom worksheet image region by region and compares faces,
garlands, jacket, kurta and sari. It showed that the Wilcom design was made from a different version of the
photo (the bride sits ~2% further right and the Wilcom frame extends below the supplied photo), so an exact
pixel match is not possible from this photo; differences are judged region by region and by eye.
| Wilcom reference | – | – | 19 | 436k | 404 |

(v1.2 and later are scored against the enhanced picture they aim for.)
⁴ Measured on four free sample photos (not the wedding photo): trims 1,417 → 1,315, 1,632 → 1,592,
1,102 → 1,096 and 769 → 717, with the look unchanged; stitches under 0.3 mm after rounding went from
3,000–6,400 per file to none.
¹ v1.4 also sharpens the faces in its target. Scored against the same unsharpened picture as v1.3,
v1.4 is better on faces: colour error 4.9 vs 5.3, detail 0.845 vs 0.827.
² v1.5 deliberately moves colour toward the Wilcom stitch-out (lighter teal and hair, pinker sari,
whiter garlands), so colour is judged against Wilcom region by region instead: sari chroma 50 (Wilcom 51),
teal L 41 / chroma 14 (Wilcom 44 / 18), garland yellowness b 8.5 (Wilcom 6). Face stripe texture
noise 9.1 (v1.4: 9.9).
³ v1.10 was checked on a test portrait, not the wedding photo: on a light head beside a grey backdrop the old clean-up
removed 17% of the head (white blotches in hair, beard and ears), v1.10 removes none of it and still removes a real wall patch.
Sewing fill chains top row first (to hide the seam lines) costs about 10% more trims and slightly fewer jumps.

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
