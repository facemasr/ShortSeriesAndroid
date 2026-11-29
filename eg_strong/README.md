# EG Strong
Independent Arabic/English Android catalog companion for EGY Player (package com.egyshow.player). The existing player is unchanged.

The APK inspection confirmed the third-party API base and route strings categories, categories/{id}/channels, channel/{id}, events, event/{id}. HTTP response bodies, pagination, authentication and playback rights could not be verified. The adapter is deliberately provisional and uses no extracted credentials, private signing keys, or access-control bypass. Configure an API base only for a service you are authorized to access and redistribute. Version 1.0.1 defaults to https://deft.yacinelive.com/api/ as supplied and authorized by the user; an explicit nonempty build override takes precedence. Original DEX annotations confirm data arrays, nested category child_count and team_1/team_2 event fields. Only direct HTTPS streams without additional playback requirements are passed to the existing player.

## Build locally
With Flutter and Android SDK installed, create a temporary Flutter Android project:
```sh
flutter create --platforms=android --org com.egyshow eg_strong_build
cd eg_strong_build
cp ../eg_strong/pubspec.yaml .
cp ../eg_strong/lib/main.dart lib/main.dart
# Change Android namespace/applicationId to com.egyshow.egstrong.
# Copy android-template/MainActivity.kt to the matching Kotlin package directory.
# Add android.permission.INTERNET to the main Android manifest.
flutter pub get
flutter analyze lib
flutter build apk --debug --dart-define=EG_STRONG_API_BASE=https://your-authorized-api.example/api/
```

Requires EGY Player installed with an ACTION_VIEW filter for HTTPS playback; the companion sends explicit package intents. Verify the production APK manifest, actual JSON schema, authorized stream URLs, pagination, authentication and device playback before release. Version 1.0.0 built successfully; version 1.0.1 requires new build and live API/device validation.
