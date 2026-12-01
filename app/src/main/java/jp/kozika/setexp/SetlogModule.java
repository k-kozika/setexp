package jp.kozika.setexp;

import android.app.Activity;
import android.content.Context;
import android.content.ContextWrapper;
import android.content.Intent;
import android.net.Uri;
import android.view.View;
import android.widget.Toast;

import java.lang.ref.WeakReference;
import java.lang.reflect.Method;
import java.util.WeakHashMap;
import java.util.Properties;

import io.github.libxposed.api.XposedInterface;
import io.github.libxposed.api.XposedModule;
import io.github.libxposed.api.XposedModuleInterface.PackageLoadedParam;
import jp.kozika.setexp.PickedMediaImporter.ImportedMedia;
import jp.kozika.setexp.targets.SetlogTarget;

public class SetlogModule extends XposedModule {
    private final WeakHashMap<Activity, PendingRequest> pendingRequests = new WeakHashMap<>();
    private HookRegistrar hooks;
    private TargetResolver resolver;
    private Properties targets;
    private TargetBindings.Capture capture;
    private TargetBindings.Zip zip;

    @Override
    @android.annotation.TargetApi(29) // This libxposed lifecycle callback requires Android 10.
    public void onPackageLoaded(PackageLoadedParam param) {
        if (!SetlogTarget.TARGET_PACKAGE.equals(param.getPackageName())) {
            return;
        }
        hooks = new HookRegistrar(this);
        resolver = new TargetResolver(param.getDefaultClassLoader());
        hooks.info("Resolving Setlog media picker hooks with DexKit");
        try {
            targets = TargetCache.resolve(param.getApplicationInfo(), param.getDefaultClassLoader(), hooks);
        } catch (Throwable e) {
            hooks.warn("DexKit initialization failed; picker hooks disabled", e);
            return;
        }
        if (!installActivityResultHook()) return;
        installCaptureHook();
        installZipHook();
    }

    private void installCaptureHook() {
        try {
            capture = new TargetBindings.Capture(targets, resolver.classLoader());
            hook(capture.inflate)
                    .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
                    .intercept(chain -> {
                        Object result = chain.proceed();
                        if (result instanceof View) {
                            Object fragment = chain.getThisObject();
                            UiButtonInjector.injectCapture((View) result, resolver,
                                    ignored -> launchPicker((View) result, fragment, PendingRequest.Mode.CAPTURE));
                        }
                        return result;
                    });
            hooks.info("Capture picker hook installed");
        } catch (Throwable throwable) {
            hooks.warn("Capture picker hook disabled", throwable);
        }
    }

    private void installZipHook() {
        try {
            zip = new TargetBindings.Zip(targets, resolver.classLoader());
            hook(zip.inflate)
                    .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
                    .intercept(chain -> {
                        Object result = chain.proceed();
                        if (result instanceof View) {
                            Object fragment = chain.getThisObject();
                            UiButtonInjector.injectZip((View) result,
                                    ignored -> launchPicker((View) result, fragment, PendingRequest.Mode.ZIP));
                        }
                        return result;
                    });
            hooks.info("Zip picker hook installed");
        } catch (Throwable throwable) {
            hooks.warn("Zip picker hook disabled", throwable);
        }
    }

    private boolean installActivityResultHook() {
        try {
            Class<?> activityBaseClass = resolver.findClass(SetlogTarget.MAIN_ACTIVITY_CLASS);
            Method method = null;
            while (activityBaseClass != null) {
                try {
                    method = activityBaseClass.getDeclaredMethod("onActivityResult", int.class, int.class, Intent.class);
                    break;
                } catch (NoSuchMethodException ignored) {
                    activityBaseClass = activityBaseClass.getSuperclass();
                }
            }
            if (method == null) throw new NoSuchMethodException("MainActivity.onActivityResult");
            method.setAccessible(true);
            hook(method)
                    .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
                    .intercept(chain -> {
                        Object result = chain.proceed();
                        int requestCode = ((Integer) chain.getArg(0)).intValue();
                        int resultCode = ((Integer) chain.getArg(1)).intValue();
                        Intent data = (Intent) chain.getArg(2);
                        Object thisObject = chain.getThisObject();
                        if (thisObject instanceof Activity) {
                            handleActivityResult((Activity) thisObject, requestCode, resultCode, data);
                        }
                        return result;
                    });
            hooks.info("Activity result hook installed");
            return true;
        } catch (Throwable throwable) {
            hooks.warn("Activity result hook disabled", throwable);
            return false;
        }
    }

    private void launchPicker(View root, Object fragment, PendingRequest.Mode mode) {
        Activity activity = activityFrom(root.getContext());
        if (activity == null) {
            activity = activityFromFragment(fragment);
        }
        if (activity == null) {
            Toast.makeText(root.getContext(), "Could not open media picker", Toast.LENGTH_SHORT).show();
            return;
        }
        int requestCode = mode == PendingRequest.Mode.CAPTURE
                ? PickerLauncher.REQUEST_CAPTURE_PICK
                : PickerLauncher.REQUEST_ZIP_PICK;
        boolean launched = PickerLauncher.launch(activity, requestCode, mode == PendingRequest.Mode.CAPTURE);
        if (launched) {
            pendingRequests.put(activity, new PendingRequest(mode, fragment));
        }
    }

    private void handleActivityResult(Activity activity, int requestCode, int resultCode, Intent data) {
        if (!PickerLauncher.isOwnedRequest(requestCode)) {
            return;
        }
        PendingRequest pending = pendingRequests.remove(activity);
        if (pending == null || resultCode != Activity.RESULT_OK || data == null || data.getData() == null) {
            return;
        }
        Object fragment = pending.fragmentRef.get();
        if (fragment == null) {
            return;
        }
        try {
            Uri uri = data.getData();
            ImportedMedia media = PickedMediaImporter.importMedia(
                    activity,
                    uri,
                    pending.mode == PendingRequest.Mode.CAPTURE ? "setexp-picker/capture" : "zip-picker"
            );
            if (pending.mode == PendingRequest.Mode.CAPTURE) {
                deliverCapture(fragment, media);
            } else {
                deliverZip(fragment, media);
            }
        } catch (Throwable throwable) {
            hooks.warn("Failed to import picked media", throwable);
            Toast.makeText(activity, "Could not import media", Toast.LENGTH_SHORT).show();
        }
    }

    private void deliverCapture(Object fragment, ImportedMedia media) throws Exception {
        Object cameraResult = capture.newResult(
                Uri.fromFile(media.file),
                media.mimeType,
                media.durationMs,
                media.width,
                media.height,
                1, // Imported media is not a mirrored front-camera capture.
                media.hasAudio,
                Long.valueOf(media.timestampMs),
                Integer.valueOf(media.utcOffsetSeconds),
                emptyToNull(media.countryCode)
        );
        capture.deliver.invoke(fragment, cameraResult);
    }

    private void deliverZip(Object fragment, ImportedMedia media) throws Exception {
        if (media.isVideo()) {
            throw new IllegalArgumentException("Zip picker only accepts photos");
        }
        Object dimensions = zip.sizeConstructor.newInstance((double) media.width, (double) media.height);
        Object context = zip.newContext(media.utcOffsetSeconds, media.timestampMs,
                emptyToNull(media.countryCode));
        zip.file.set(fragment, media.file);
        zip.mime.set(fragment, media.mimeType);
        zip.audio.setBoolean(fragment, false);
        zip.dimensions.set(fragment, dimensions);
        zip.context.set(fragment, context);
        zip.refresh.invoke(fragment);
    }

    private static Activity activityFrom(Context context) {
        Context current = context;
        while (current instanceof ContextWrapper) {
            if (current instanceof Activity) {
                return (Activity) current;
            }
            current = ((ContextWrapper) current).getBaseContext();
        }
        return current instanceof Activity ? (Activity) current : null;
    }

    private static Activity activityFromFragment(Object fragment) {
        if (fragment == null) {
            return null;
        }
        for (Method method : fragment.getClass().getMethods()) {
            if (method.getParameterCount() != 0 || !Activity.class.isAssignableFrom(method.getReturnType())
                    || java.lang.reflect.Modifier.isStatic(method.getModifiers())) continue;
            try {
                method.setAccessible(true);
                Object result = method.invoke(fragment);
                if (result instanceof Activity) {
                    return (Activity) result;
                }
                if (result instanceof Context) {
                    Activity activity = activityFrom((Context) result);
                    if (activity != null) {
                        return activity;
                    }
                }
            } catch (ReflectiveOperationException ignored) {
            }
        }
        return null;
    }

    private static String emptyToNull(String value) {
        return value == null || value.isEmpty() ? null : value;
    }

    private static final class PendingRequest {
        enum Mode {
            CAPTURE,
            ZIP
        }

        final Mode mode;
        final WeakReference<Object> fragmentRef;

        PendingRequest(Mode mode, Object fragment) {
            this.mode = mode;
            this.fragmentRef = new WeakReference<>(fragment);
        }
    }
}
