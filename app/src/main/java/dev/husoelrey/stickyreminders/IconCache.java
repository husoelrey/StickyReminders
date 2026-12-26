package dev.husoelrey.stickyreminders;

import android.app.Notification;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.Icon;
import android.util.Log;

import java.io.File;
import java.io.FileOutputStream;
import java.util.concurrent.ConcurrentHashMap;

final class IconCache {

    private static final String TAG = "StickyReminders";
    private static final int ICON_SIZE_PX = 96;
    private static final ConcurrentHashMap<String, Bitmap> MEMORY = new ConcurrentHashMap<>();

    private IconCache() {
    }

    private static File iconFile(Context context, String pkg) {
        Context de = context.getApplicationContext().createDeviceProtectedStorageContext();
        String safe = pkg.replaceAll("[^a-zA-Z0-9._-]", "_");
        return new File(de.getFilesDir(), "icon_" + safe + ".png");
    }

    static void captureFromNotification(Context context, String pkg, Notification notification) {
        if (pkg == null || notification == null) {
            return;
        }
        Icon smallIcon = notification.getSmallIcon();
        if (smallIcon == null) {
            return;
        }
        try {
            Context targetCtx = context.createPackageContext(pkg, 0);
            Drawable drawable = smallIcon.loadDrawable(targetCtx);
            if (drawable == null) {
                return;
            }
            Bitmap bmp = Bitmap.createBitmap(ICON_SIZE_PX, ICON_SIZE_PX, Bitmap.Config.ARGB_8888);
            Canvas canvas = new Canvas(bmp);
            drawable.setBounds(0, 0, ICON_SIZE_PX, ICON_SIZE_PX);
            drawable.draw(canvas);

            // Reject opaque full-bleed icons (they turn into solid squares in the status bar).
            if (!hasTransparentBorder(bmp)) {
                bmp.recycle();
                return;
            }

            MEMORY.put(pkg, bmp);
            File out = iconFile(context, pkg);
            File tmp = new File(out.getParentFile(), out.getName() + ".tmp");
            try (FileOutputStream fos = new FileOutputStream(tmp)) {
                bmp.compress(Bitmap.CompressFormat.PNG, 100, fos);
                fos.flush();
                fos.getFD().sync();
            }
            if (!tmp.renameTo(out)) {
                tmp.delete();
            }
            Log.d(TAG, "Captured status-bar small icon for " + pkg);
        } catch (Throwable t) {
            Log.w(TAG, "Could not capture small icon for " + pkg + ": " + t.getMessage());
        }
    }

    static Icon getSmallIcon(Context context, String pkg) {
        Bitmap bmp = MEMORY.get(pkg);
        if (bmp == null) {
            File f = iconFile(context, pkg);
            if (f.exists()) {
                try {
                    bmp = BitmapFactory.decodeFile(f.getAbsolutePath());
                    if (bmp != null) {
                        MEMORY.put(pkg, bmp);
                    }
                } catch (Throwable t) {
                    Log.w(TAG, "Failed to load cached icon for " + pkg, t);
                }
            }
        }
        if (bmp != null) {
            return Icon.createWithBitmap(bmp);
        }
        return Icon.createWithResource(context.getApplicationContext(),
                Targets.fallbackSmallIconRes(pkg));
    }

    private static boolean hasTransparentBorder(Bitmap bmp) {
        int max = bmp.getWidth() - 1;
        int transparentCorners = 0;
        if (Color.alpha(bmp.getPixel(0, 0)) < 32) transparentCorners++;
        if (Color.alpha(bmp.getPixel(max, 0)) < 32) transparentCorners++;
        if (Color.alpha(bmp.getPixel(0, max)) < 32) transparentCorners++;
        if (Color.alpha(bmp.getPixel(max, max)) < 32) transparentCorners++;
        return transparentCorners >= 3;
    }
}
