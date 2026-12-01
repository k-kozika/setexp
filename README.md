# SetExp

SetExp is an Xposed module that adds a gallery picker to Setlog’s capture screen. Selected photos and videos use Setlog’s normal upload flow.

## Build and use

```sh
./gradlew :app:assembleDebug
```

Install `app/build/outputs/apk/debug/app-debug.apk`, enable the module for Setlog in your Xposed manager, then restart Setlog.
