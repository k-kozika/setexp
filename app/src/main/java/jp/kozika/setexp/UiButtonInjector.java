package jp.kozika.setexp;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.os.Build;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewTreeObserver;
import android.widget.FrameLayout;
import android.widget.ImageButton;

import jp.kozika.setexp.targets.SetlogTarget;

final class UiButtonInjector {
    private static final String CAPTURE_DESCRIPTION = "Choose photo or video";
    private static final String ZIP_DESCRIPTION = "Choose photo";

    private UiButtonInjector() {
    }

    static boolean injectCapture(View root, TargetResolver resolver, View.OnClickListener listener) {
        Context context = root.getContext();
        int clusterId = resolver.id(context, "capture_cluster");
        View cluster = root.findViewById(clusterId);
        if (!(cluster instanceof FrameLayout)) {
            int rowId = resolver.id(context, "capture_row");
            cluster = root.findViewById(rowId);
        }
        if (!(cluster instanceof FrameLayout) || containsDescription((ViewGroup) cluster, CAPTURE_DESCRIPTION)) {
            return false;
        }
        View flip = root.findViewById(resolver.id(context, "flip_button"));
        return injectAbove((FrameLayout) cluster, flip, CAPTURE_DESCRIPTION, listener);
    }

    static boolean injectZip(View root, View.OnClickListener listener) {
        ViewGroup host = bestFrameLayout(root);
        if (host == null || containsDescription(host, ZIP_DESCRIPTION)) {
            return false;
        }
        Context context = root.getContext();
        int descriptionId = context.getResources().getIdentifier("camera_flip", "string", SetlogTarget.TARGET_PACKAGE);
        if (!(host instanceof FrameLayout) || descriptionId == 0) {
            return false;
        }
        View flip = findDescription(root, context.getString(descriptionId));
        return injectAbove((FrameLayout) host, flip, ZIP_DESCRIPTION, listener);
    }

    private static boolean injectAbove(FrameLayout host, View anchor, String description, View.OnClickListener listener) {
        if (anchor == null) {
            return false;
        }
        Context context = host.getContext();
        ImageButton button = newButton(context, description, listener);
        int size = dp(context, 50);
        int gap = dp(context, 12);
        FrameLayout.LayoutParams params = new FrameLayout.LayoutParams(size, size);
        params.gravity = Gravity.TOP | Gravity.LEFT;
        button.setVisibility(View.INVISIBLE);
        host.addView(button, params);
        int[] anchorLocation = new int[2];
        int[] hostLocation = new int[2];
        Rect visibleBounds = new Rect();
        RectF anchorBounds = new RectF();
        Matrix anchorToHost = new Matrix();
        int edge = dp(context, 8);
        // The controls can live in different containers and move without another layout pass.
        ViewTreeObserver.OnPreDrawListener position = () -> {
            boolean visible = anchor.isShown() && anchor.getWidth() > 0 && anchor.getHeight() > 0
                    && host.getLocalVisibleRect(visibleBounds)
                    && visibleBounds.width() >= size + 2 * edge
                    && visibleBounds.height() >= size + 2 * edge;
            button.setVisibility(visible ? View.VISIBLE : View.INVISIBLE);
            if (visible) {
                anchorBounds.set(0, 0, anchor.getWidth(), anchor.getHeight());
                if (Build.VERSION.SDK_INT >= 29) {
                    anchorToHost.reset();
                    anchor.transformMatrixToGlobal(anchorToHost);
                    host.transformMatrixToLocal(anchorToHost);
                    anchorToHost.mapRect(anchorBounds);
                } else {
                    anchor.getLocationInWindow(anchorLocation);
                    host.getLocationInWindow(hostLocation);
                    anchorBounds.offset(anchorLocation[0] - hostLocation[0], anchorLocation[1] - hostLocation[1]);
                }
                float x = anchorBounds.centerX() - size / 2f;
                float y = anchorBounds.top - size - gap;
                button.setX(Math.max(visibleBounds.left + edge,
                        Math.min(x, visibleBounds.right - edge - size)) + host.getScrollX());
                button.setY(Math.max(visibleBounds.top + edge,
                        Math.min(y, visibleBounds.bottom - edge - size)) + host.getScrollY());
            }
            return true;
        };
        button.addOnAttachStateChangeListener(new View.OnAttachStateChangeListener() {
            @Override
            public void onViewAttachedToWindow(View view) {
                view.getViewTreeObserver().addOnPreDrawListener(position);
            }

            @Override
            public void onViewDetachedFromWindow(View view) {
                if (view.getViewTreeObserver().isAlive()) {
                    view.getViewTreeObserver().removeOnPreDrawListener(position);
                }
            }
        });
        if (button.isAttachedToWindow()) {
            button.getViewTreeObserver().addOnPreDrawListener(position);
        }
        return true;
    }

    private static View findDescription(View view, String description) {
        CharSequence value = view.getContentDescription();
        if (value != null && description.contentEquals(value)) {
            return view;
        }
        if (view instanceof ViewGroup) {
            ViewGroup group = (ViewGroup) view;
            for (int i = 0; i < group.getChildCount(); i++) {
                View match = findDescription(group.getChildAt(i), description);
                if (match != null) {
                    return match;
                }
            }
        }
        return null;
    }

    private static ImageButton newButton(Context context, String description, View.OnClickListener listener) {
        ImageButton button = new ImageButton(context);
        button.setContentDescription(description);
        button.setScaleType(ImageButton.ScaleType.CENTER);
        button.setPadding(dp(context, 12), dp(context, 12), dp(context, 12), dp(context, 12));
        GradientDrawable background = new GradientDrawable();
        background.setShape(GradientDrawable.OVAL);
        background.setColor(Color.argb(150, 0, 0, 0));
        background.setStroke(dp(context, 1), Color.argb(210, 255, 255, 255));
        button.setBackground(background);
        button.setImageDrawable(new GalleryDrawable());
        button.setColorFilter(Color.WHITE);
        button.setOnClickListener(listener);
        button.setFocusable(true);
        return button;
    }

    private static ViewGroup bestFrameLayout(View root) {
        if (root instanceof FrameLayout) {
            return (FrameLayout) root;
        }
        if (!(root instanceof ViewGroup)) {
            return null;
        }
        ViewGroup group = (ViewGroup) root;
        for (int i = 0; i < group.getChildCount(); i++) {
            ViewGroup candidate = bestFrameLayout(group.getChildAt(i));
            if (candidate instanceof FrameLayout) {
                return candidate;
            }
        }
        return group;
    }

    private static boolean containsDescription(ViewGroup group, String description) {
        for (int i = 0; i < group.getChildCount(); i++) {
            View child = group.getChildAt(i);
            CharSequence childDescription = child.getContentDescription();
            if (childDescription != null && description.contentEquals(childDescription)) {
                return true;
            }
            if (child instanceof ViewGroup && containsDescription((ViewGroup) child, description)) {
                return true;
            }
        }
        return false;
    }

    private static int dp(Context context, int value) {
        return Math.round(value * context.getResources().getDisplayMetrics().density);
    }

    private static final class GalleryDrawable extends Drawable {
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);

        @Override
        public void draw(Canvas canvas) {
            RectF bounds = new RectF(getBounds());
            float stroke = Math.max(2f, bounds.width() / 13f);
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(stroke);
            paint.setStrokeJoin(Paint.Join.ROUND);
            paint.setStrokeCap(Paint.Cap.ROUND);
            paint.setColor(Color.WHITE);
            float pad = stroke * 1.4f;
            RectF frame = new RectF(bounds.left + pad, bounds.top + pad, bounds.right - pad, bounds.bottom - pad);
            canvas.drawRoundRect(frame, stroke * 1.5f, stroke * 1.5f, paint);
            paint.setStyle(Paint.Style.FILL);
            canvas.drawCircle(frame.left + frame.width() * 0.72f, frame.top + frame.height() * 0.28f, stroke * 1.15f, paint);
            android.graphics.Path path = new android.graphics.Path();
            path.moveTo(frame.left + stroke, frame.bottom - stroke);
            path.lineTo(frame.left + frame.width() * 0.42f, frame.top + frame.height() * 0.56f);
            path.lineTo(frame.left + frame.width() * 0.58f, frame.top + frame.height() * 0.70f);
            path.lineTo(frame.right - stroke, frame.top + frame.height() * 0.45f);
            path.lineTo(frame.right - stroke, frame.bottom - stroke);
            path.close();
            canvas.drawPath(path, paint);
        }

        @Override
        public void setAlpha(int alpha) {
            paint.setAlpha(alpha);
        }

        @Override
        public void setColorFilter(android.graphics.ColorFilter colorFilter) {
            paint.setColorFilter(colorFilter);
        }

        @Override
        public int getOpacity() {
            return android.graphics.PixelFormat.TRANSLUCENT;
        }
    }
}
