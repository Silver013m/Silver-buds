# SILVER BUDS

Android companion app for generic Bluetooth earbuds.

## Current foundation
- Kotlin + Jetpack Compose
- Neon purple/blue dark interface
- Persian / English language switch
- Bluetooth permission and paired-device discovery foundation

## Important compatibility note
Generic Android Bluetooth APIs do not expose every earbud feature. Per-earbud battery, touch remapping, ANC, and vendor-specific controls require device/profile support. The app must show unavailable data honestly rather than inventing values.

## Build
Open this project in Android Studio and build the `:app` configuration.
