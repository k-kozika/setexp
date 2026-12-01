package jp.kozika.setexp;

import android.content.ContentResolver;
import android.content.Context;
import android.database.Cursor;
import android.graphics.BitmapFactory;
import android.media.ExifInterface;
import android.media.MediaMetadataRetriever;
import android.net.Uri;
import android.provider.OpenableColumns;
import android.text.TextUtils;
import android.webkit.MimeTypeMap;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.Locale;

final class PickedMediaImporter {
    static final class ImportedMedia {
        final File file;
        final String mimeType;
        final long durationMs;
        final int width;
        final int height;
        final boolean hasAudio;
        final long timestampMs;
        final int utcOffsetSeconds;
        final String countryCode;

        ImportedMedia(File file, String mimeType, long durationMs, int width, int height,
                      boolean hasAudio, long timestampMs, int utcOffsetSeconds, String countryCode) {
            this.file = file;
            this.mimeType = mimeType;
            this.durationMs = durationMs;
            this.width = width;
            this.height = height;
            this.hasAudio = hasAudio;
            this.timestampMs = timestampMs;
            this.utcOffsetSeconds = utcOffsetSeconds;
            this.countryCode = countryCode;
        }

        boolean isVideo() {
            return mimeType != null && mimeType.toLowerCase(Locale.US).startsWith("video/");
        }
    }

    private PickedMediaImporter() {
    }

    static ImportedMedia importMedia(Context context, Uri uri, String cacheChild) throws IOException {
        ContentResolver resolver = context.getContentResolver();
        String mime = resolver.getType(uri);
        String displayName = displayName(resolver, uri);
        if (TextUtils.isEmpty(mime)) {
            mime = mimeFromName(displayName);
        }
        if (TextUtils.isEmpty(mime)) {
            mime = "image/jpeg";
        }

        File directory = new File(context.getCacheDir(), cacheChild);
        if (!directory.exists() && !directory.mkdirs()) {
            throw new IOException("Could not create " + directory);
        }
        File file = new File(directory, "picked-" + System.currentTimeMillis() + extensionFor(mime, displayName));
        copy(resolver, uri, file);

        long now = System.currentTimeMillis();
        int offsetSeconds = java.util.TimeZone.getDefault().getOffset(now) / 1000;
        String country = Locale.getDefault().getCountry();
        String normalizedMime = mime.toLowerCase(Locale.US);
        if (normalizedMime.startsWith("video/")) {
            return readVideo(file, mime, now, offsetSeconds, country);
        }
        return readImage(file, mime, now, offsetSeconds, country);
    }

    private static ImportedMedia readImage(File file, String mime, long timestampMs,
                                           int utcOffsetSeconds, String countryCode) {
        BitmapFactory.Options options = new BitmapFactory.Options();
        options.inJustDecodeBounds = true;
        BitmapFactory.decodeFile(file.getAbsolutePath(), options);
        int width = Math.max(1, options.outWidth);
        int height = Math.max(1, options.outHeight);
        try {
            int orientation = new ExifInterface(file.getAbsolutePath()).getAttributeInt(
                    ExifInterface.TAG_ORIENTATION,
                    ExifInterface.ORIENTATION_NORMAL
            );
            if (orientation == ExifInterface.ORIENTATION_ROTATE_90
                    || orientation == ExifInterface.ORIENTATION_ROTATE_270
                    || orientation == ExifInterface.ORIENTATION_TRANSPOSE
                    || orientation == ExifInterface.ORIENTATION_TRANSVERSE) {
                int tmp = width;
                width = height;
                height = tmp;
            }
        } catch (IOException ignored) {
        }
        return new ImportedMedia(file, mime, 0L, width, height, false,
                timestampMs, utcOffsetSeconds, countryCode);
    }

    private static ImportedMedia readVideo(File file, String mime, long timestampMs,
                                           int utcOffsetSeconds, String countryCode) {
        MediaMetadataRetriever retriever = new MediaMetadataRetriever();
        long duration = 0L;
        int width = 1;
        int height = 1;
        boolean hasAudio = false;
        try {
            retriever.setDataSource(file.getAbsolutePath());
            duration = parseLong(retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION), 0L);
            width = Math.max(1, (int) parseLong(retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH), 1L));
            height = Math.max(1, (int) parseLong(retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT), 1L));
            int rotation = (int) parseLong(retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION), 0L);
            if (rotation == 90 || rotation == 270) {
                int tmp = width;
                width = height;
                height = tmp;
            }
            hasAudio = !TextUtils.isEmpty(retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_HAS_AUDIO));
        } catch (RuntimeException ignored) {
        } finally {
            try {
                retriever.release();
            } catch (IOException | RuntimeException ignored) {
            }
        }
        return new ImportedMedia(file, mime, duration, width, height, hasAudio,
                timestampMs, utcOffsetSeconds, countryCode);
    }

    private static long parseLong(String value, long fallback) {
        if (value == null) {
            return fallback;
        }
        try {
            return Long.parseLong(value);
        } catch (NumberFormatException ignored) {
            return fallback;
        }
    }

    private static void copy(ContentResolver resolver, Uri uri, File target) throws IOException {
        try (InputStream input = resolver.openInputStream(uri);
             FileOutputStream output = new FileOutputStream(target)) {
            if (input == null) {
                throw new IOException("Could not open " + uri);
            }
            byte[] buffer = new byte[64 * 1024];
            int read;
            while ((read = input.read(buffer)) != -1) {
                output.write(buffer, 0, read);
            }
        }
    }

    private static String displayName(ContentResolver resolver, Uri uri) {
        try (Cursor cursor = resolver.query(uri, new String[]{OpenableColumns.DISPLAY_NAME}, null, null, null)) {
            if (cursor != null && cursor.moveToFirst()) {
                return cursor.getString(0);
            }
        } catch (RuntimeException ignored) {
        }
        return null;
    }

    private static String mimeFromName(String displayName) {
        if (TextUtils.isEmpty(displayName)) {
            return null;
        }
        int dot = displayName.lastIndexOf('.');
        if (dot < 0 || dot == displayName.length() - 1) {
            return null;
        }
        return MimeTypeMap.getSingleton().getMimeTypeFromExtension(
                displayName.substring(dot + 1).toLowerCase(Locale.US)
        );
    }

    private static String extensionFor(String mime, String displayName) {
        String extension = MimeTypeMap.getSingleton().getExtensionFromMimeType(mime);
        if (!TextUtils.isEmpty(extension)) {
            return "." + extension;
        }
        if (!TextUtils.isEmpty(displayName)) {
            int dot = displayName.lastIndexOf('.');
            if (dot >= 0 && dot < displayName.length() - 1) {
                return displayName.substring(dot);
            }
        }
        return mime != null && mime.startsWith("video/") ? ".mp4" : ".jpg";
    }
}
