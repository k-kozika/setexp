package jp.kozika.setexp;

import android.app.Activity;
import android.content.ActivityNotFoundException;
import android.content.Intent;
import android.os.Build;
import android.provider.MediaStore;
import android.widget.Toast;

final class PickerLauncher {
    static final int REQUEST_CAPTURE_PICK = 0x5e70;
    static final int REQUEST_ZIP_PICK = 0x5e71;

    private PickerLauncher() {
    }

    static boolean isOwnedRequest(int requestCode) {
        return requestCode == REQUEST_CAPTURE_PICK || requestCode == REQUEST_ZIP_PICK;
    }

    static boolean launch(Activity activity, int requestCode, boolean allowVideo) {
        Intent intent = buildIntent(allowVideo);
        try {
            activity.startActivityForResult(intent, requestCode);
            return true;
        } catch (ActivityNotFoundException firstFailure) {
            try {
                activity.startActivityForResult(buildOpenDocumentIntent(allowVideo), requestCode);
                return true;
            } catch (ActivityNotFoundException secondFailure) {
                Toast.makeText(activity, "No media picker found", Toast.LENGTH_SHORT).show();
                return false;
            }
        }
    }

    private static Intent buildIntent(boolean allowVideo) {
        if (Build.VERSION.SDK_INT >= 33) {
            Intent intent = new Intent(MediaStore.ACTION_PICK_IMAGES);
            if (!allowVideo) {
                intent.setType("image/*");
            }
            intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
            return intent;
        }
        return buildOpenDocumentIntent(allowVideo);
    }

    private static Intent buildOpenDocumentIntent(boolean allowVideo) {
        Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT);
        intent.addCategory(Intent.CATEGORY_OPENABLE);
        if (allowVideo) {
            intent.setType("*/*");
            intent.putExtra(Intent.EXTRA_MIME_TYPES, new String[]{"image/*", "video/*"});
        } else {
            intent.setType("image/*");
        }
        intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
        return intent;
    }
}
