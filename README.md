# Gallery

A clean-room reimplementation of the Honor gallery app (`com.hihonor.photos`),
written from scratch in Kotlin with Jetpack Compose. The original APK was
pulled from an Honor Magic V5 and analyzed locally with REA, JADX and Apktool.
This project contains no decompiled Honor code and does not reuse Honor's
package name or signing key.

## Features

The app ships as `app.galeria`, minSdk 35, targetSdk 36.

- MediaStore library with a timeline, search and notes, albums, favorites,
  trash, a private vault, a map view, manually named people, memories and an
  annual review.
- Image and video viewer with zoom, slideshow, playback speed, EXIF details,
  histogram, share, duplicate, rename and print.
- Image editor with crop, straighten, rotate, mirror, filters, color and tone
  adjustments, drawing, mosaic, text, borders, watermarks, moon composition and
  a magnifier.
- Create grid with batch editing, instant photo templates, collage, image sequence
  export to MP4 and video trim with Media3.
- A home screen widget, a `GET_CONTENT` picker and `VIEW`, `SEND`,
  `SEND_MULTIPLE` and `EDIT` entry points.

## Download

- **F-Droid client** (F-Droid, Droid-ify, Neo Store...): add the repository of
  the cloudless.club apps, `https://fdroid.cloudless.club/repo`, with the
  fingerprint `A48781F4D34B36BD22F64093BEFD5AA184047E42388758EFD7167FD224176F4A`,
  or open [this link](fdroidrepos://fdroid.cloudless.club/repo?fingerprint=a48781f4d34b36bd22f64093befd5aa184047e42388758efd7167fd224176f4a)
  on the phone. It is maintained in
  [gnacho/cloudless-fdroid](https://github.com/gnacho/cloudless-fdroid).
- **APK**: download it from [the latest release](https://github.com/gnacho/gallery/releases/latest).

Both are the same APK signed with the same key, so you can move from one to the
other without reinstalling. The repository also has dev builds (`X.Y.Z-dev.N`)
of `main`, which the client only offers if you turn on beta versions. Requires Android 15 or newer.

## Build

```sh
./gradlew clean testDebugUnitTest assembleDebug lintDebug --no-daemon
ANDROID_SERIAL=emulator-5554 ./gradlew connectedDebugAndroidTest --no-daemon
```

The suite runs 85 JVM tests in 45 classes and 8 instrumented tests in 5
classes on an Android 17 AVD with synthetic media only.

## Status

This is not a pixel-perfect clone. The original feature matrix records 33
verified features, 21 implemented and 9 blocked. The newer features record 3
verified, 3 implemented and 4 blocked. `verified` means behavior and build
tests passed, not full validation on a physical device or parity with
MagicOS.

Features that depend on Honor's private services are not presented as local
equivalents. That covers generative AI, Honor Cloud, proprietary casting,
private templates, Motion Photo and automatic face recognition. Emulator
captures exist in light and dark themes, but pixel parity is still unproven.
Biometrics, zoom gestures, unfolded geometry, Android 15/16 and codec or
service compatibility with MagicOS still need validation.

## License

GNU AGPL-3.0. See [LICENSE](LICENSE).
