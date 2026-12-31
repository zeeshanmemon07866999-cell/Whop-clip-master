# Whop Clip Master for Android

Turns a long video (up to 3 GB) into vertical clips that follow your Whop campaign rules. Everything runs on the phone.

Install: open the newest entry under Releases on your phone and tap `Whop-Clip-Master.apk`. Needs Android 9 or newer on a 64-bit phone.

GitHub builds the app on every change and first runs the whole workflow on an emulated phone (`.github/workflows/android.yml`).

Code: `core` finds moments and reads rules, `Speech` listens, `Look` draws text and logo, `Video` makes and checks clips, `Engine` runs jobs, `assets` holds the screens.
Speech recognition: sherpa-onnx (Apache-2.0) with NVIDIA Parakeet TDT-CTC 110M (CC-BY-4.0) and Silero VAD (MIT). Fonts: SIL Open Font License.
