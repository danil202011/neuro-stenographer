# iOS

SwiftUI MVP for iPhone and iPad. It records mono WAV audio, keeps recording while the app is in the background, and displays Russian draft captions during capture using the local T-one model through the official sherpa-onnx Swift package. The model runs on the device; no speech audio is sent to a service.

The current iOS scope covers recording, live captions, local recording history, and sharing audio. Final GigaAM recognition, speaker diarization, meeting protocol generation, and the full transcript editor remain in the Android app.

## Build on a Mac

Use macOS with Xcode 16 or newer. From the repository root, fetch the model archive and open the project:

```sh
bash ios/scripts/fetch-models.sh
open ios/NeuroStenographer.xcodeproj
```

Select the `NeuroStenographer` scheme and an iPhone simulator or connected iPhone, then build and run. Xcode downloads sherpa-onnx 2.0.3 through Swift Package Manager. Running on an iPhone requires signing with an Apple development team. The first launch asks for microphone permission.

The pinned T-one archive is SHA-256 verified before extraction. It contains the 138 MB ONNX model, tokens, and its license. Model files are stored under `NeuroStenographer/Resources/Models/T-one/` for the local build and are excluded from Git.

## Verification

This repository is prepared on Windows, which does not include Xcode or the iOS SDK. The `.xcodeproj` cannot be compiled or installed on an iPhone from this PC. Build and microphone/background recording still need verification on a Mac and physical iPhone.
