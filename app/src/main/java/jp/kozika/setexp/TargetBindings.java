package jp.kozika.setexp;

import android.net.Uri;
import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;

import java.io.File;
import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.Arrays;
import java.util.Properties;

final class TargetBindings {
    static final class Capture {
        final Method inflate;
        final Method deliver;
        private final Constructor<?> result;

        Capture(Properties p, ClassLoader loader) throws ReflectiveOperationException {
            Class<?> owner = type(p, "capture.class", loader);
            Class<?> media = type(p, "capture.result", loader);
            if (!android.os.Parcelable.class.isAssignableFrom(media)) throw new IllegalStateException("Not a camera result");
            inflate = inflateMethod(owner, p.getProperty("capture.inflate"));
            deliver = method(owner, p.getProperty("capture.deliver"), void.class, media);
            result = cameraResultConstructor(media);
            result.setAccessible(true);
        }

        Object newResult(Uri uri, String mimeType, long durationMs, int width, int height,
                         int lensFacing, boolean hasAudio, Long timestampMs, Integer utcOffsetSeconds,
                         String countryCode) throws ReflectiveOperationException {
            Object[] args = {uri, mimeType, durationMs, width, height, lensFacing, hasAudio,
                    timestampMs, utcOffsetSeconds, countryCode};
            if (result.getParameterCount() > args.length) {
                // Picked files have no camera effect data.
                args = Arrays.copyOf(args, result.getParameterCount());
            }
            return result.newInstance(args);
        }

        private static Constructor<?> cameraResultConstructor(Class<?> media) throws NoSuchMethodException {
            Class<?>[] args = {Uri.class, String.class, long.class, int.class, int.class,
                    int.class, boolean.class, Long.class, Integer.class, String.class};
            try {
                return media.getDeclaredConstructor(args);
            } catch (NoSuchMethodException ignored) {
                Class<?>[] withEffectData = Arrays.copyOf(args, args.length + 1);
                withEffectData[args.length] = String.class;
                return media.getDeclaredConstructor(withEffectData);
            }
        }
    }

    static final class Zip {
        final Method inflate;
        final Method refresh;
        final Field file, mime, audio, dimensions, context;
        final Constructor<?> sizeConstructor;
        private final Constructor<?> contextConstructor;

        Zip(Properties p, ClassLoader loader) throws ReflectiveOperationException {
            Class<?> owner = type(p, "zip.class", loader);
            Class<?> size = type(p, "zip.size", loader);
            Class<?> captureContext = type(p, "zip.context", loader);
            inflate = inflateMethod(owner, p.getProperty("zip.inflate"));
            refresh = method(owner, p.getProperty("zip.refresh"), void.class);
            file = uniqueField(owner, File.class);
            dimensions = uniqueField(owner, size);
            context = uniqueField(owner, captureContext);
            mime = field(owner, p.getProperty("zip.mime"), String.class);
            audio = field(owner, p.getProperty("zip.audio"), boolean.class);
            sizeConstructor = size.getDeclaredConstructor(double.class, double.class);
            contextConstructor = captureContextConstructor(captureContext);
            sizeConstructor.setAccessible(true);
            contextConstructor.setAccessible(true);
        }

        Object newContext(int utcOffsetSeconds, long timestampMs, String countryCode)
                throws ReflectiveOperationException {
            if (contextConstructor.getParameterTypes()[0] == String.class) {
                return contextConstructor.newInstance(countryCode, utcOffsetSeconds, timestampMs);
            }
            return contextConstructor.newInstance(utcOffsetSeconds, timestampMs, countryCode);
        }

        private static Constructor<?> captureContextConstructor(Class<?> context) throws NoSuchMethodException {
            try {
                return context.getDeclaredConstructor(int.class, long.class, String.class);
            } catch (NoSuchMethodException ignored) {
                return context.getDeclaredConstructor(String.class, int.class, long.class);
            }
        }
    }

    private static Class<?> type(Properties p, String key, ClassLoader loader) throws ClassNotFoundException {
        String name = p.getProperty(key);
        if (name == null) throw new IllegalStateException("Missing target " + key);
        return Class.forName(name, false, loader);
    }

    private static Method inflateMethod(Class<?> owner, String name) throws ReflectiveOperationException {
        try {
            return method(owner, name, View.class, LayoutInflater.class, ViewGroup.class);
        } catch (NoSuchMethodException ignored) {
            return method(owner, name, View.class, LayoutInflater.class, ViewGroup.class, Bundle.class);
        }
    }

    private static Method method(Class<?> owner, String name, Class<?> result, Class<?>... args)
            throws ReflectiveOperationException {
        Method method = owner.getDeclaredMethod(name, args);
        if (method.getReturnType() != result || Modifier.isStatic(method.getModifiers()))
            throw new IllegalStateException("Invalid target " + method);
        method.setAccessible(true);
        return method;
    }

    private static Field field(Class<?> owner, String name, Class<?> type) throws ReflectiveOperationException {
        Field field = owner.getDeclaredField(name);
        if (field.getType() != type || Modifier.isStatic(field.getModifiers()) || Modifier.isFinal(field.getModifiers()))
            throw new IllegalStateException("Invalid target field " + field);
        field.setAccessible(true);
        return field;
    }

    private static Field uniqueField(Class<?> owner, Class<?> type) throws ReflectiveOperationException {
        Field result = null;
        for (Field candidate : owner.getDeclaredFields()) {
            if (candidate.getType() == type && !Modifier.isStatic(candidate.getModifiers())) {
                if (result != null) throw new IllegalStateException("Ambiguous " + type + " in " + owner);
                result = field(owner, candidate.getName(), type);
            }
        }
        if (result == null) throw new NoSuchFieldException(owner + ": " + type);
        return result;
    }
}
