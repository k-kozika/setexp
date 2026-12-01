package jp.kozika.setexp;

import android.util.Log;

import io.github.libxposed.api.XposedModule;

final class HookRegistrar {
    private static final String TAG = "SetExp";

    private final XposedModule module;

    HookRegistrar(XposedModule module) {
        this.module = module;
    }

    void info(String message) {
        Log.i(TAG, message);
        module.log(Log.INFO, TAG, message);
    }

    void warn(String message, Throwable throwable) {
        Log.w(TAG, message, throwable);
        module.log(Log.WARN, TAG, message, throwable);
    }

}
