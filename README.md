<p align="center">
  <img src="docs/media/banner.svg" alt="Galleria, a small offline photo gallery for Android" width="100%">
</p>

<p align="center">
  <a href="https://github.com/mohdsabahat/Galleria/releases/latest"><img src="https://img.shields.io/github/v/release/mohdsabahat/Galleria?label=Download&style=for-the-badge&color=FFB454&labelColor=0B0B0B" alt="Download the latest release"></a>
  <img src="https://img.shields.io/badge/Android-10%2B-0B0B0B?style=for-the-badge" alt="Android 10 or newer">
  <a href="https://github.com/mohdsabahat/Galleria/actions/workflows/build.yml"><img src="https://img.shields.io/github/actions/workflow/status/mohdsabahat/Galleria/build.yml?branch=main&style=for-the-badge&labelColor=0B0B0B" alt="Build status"></a>
</p>

Galleria is a fast photo gallery in an app of about 3 MB. It finds the people in your photos, knows where they were taken and lets you search for both. All of that happens on your phone: no account, no cloud, no ads, no tracking.

## What it does

| | |
|---|---|
| **Library** | Every photo and video in one smooth grid. Pinch from 2 to 6 columns; hold and glide to choose many |
| **People** | Groups photos by face. Give people names and relations, answer yes or no when it is unsure, and correct its mistakes |
| **Search** | Combine people, places, dates and types: *"Mum and Dad in Goa last year"*, *"Delhi not videos"* |
| **Places** | Groups photos that carry a location by town, without sending that location anywhere |
| **On this day** | Photos from earlier years at the top of Collections |
| **Clean up** | Finds large videos and exact copies, and keeps deleted photos in the trash for 30 days |
| **Privacy check** | Shows what a photo gives away, such as its location, and shares a copy without it |
| **Backup** | Saves names, corrections and favourites in one file, locked with your password. The photos themselves are not in it |

## Install

1. Open the **[latest release](https://github.com/mohdsabahat/Galleria/releases/latest)** on your phone and download the `.apk` file.
2. Open the file. Android asks once whether your browser may install apps.
3. Allow access to your photos, and you are in.

To group people or name places, the app offers a small one-time download. You can update from Settings > About > Check for updates. [What's new in each version](CHANGELOG.md)

## Your photos stay yours

- Faces, names and places are worked out and stored on the phone only.
- The app goes online only when you tap: to download the face models or place names, or to check for updates. If you switch on "Suggest updates", it also looks for a new version once a week.
- Finding faces is off until you turn it on.
- It does not need Google Play services.

## Build it yourself

You need JDK 17 or newer and the Android SDK.

```sh
git clone https://github.com/mohdsabahat/Galleria.git
cd Galleria
./gradlew assembleDebug
```

The app is written in Kotlin with Android Views and MediaStore. See [the structure](docs/ARCHITECTURE.md), [the design rules](docs/UIUX.md) and [the decisions behind them](docs/DECISIONS.md).

## Made with

- [YuNet](https://github.com/opencv/opencv_zoo/tree/main/models/face_detection_yunet) finds faces (MIT)
- [EdgeFace](https://huggingface.co/Idiap/EdgeFace-XS-GAMMA) tells them apart (CC BY-NC-SA 4.0, **non-commercial use only**)
- [GeoNames](https://www.geonames.org/) provides the place names (CC BY 4.0)
- [LiteRT](https://ai.google.dev/edge/litert) runs the models (Apache 2.0)
