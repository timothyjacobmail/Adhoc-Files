package com.adhocsafety.sitereport;

import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Color;
import java.io.File;
import java.io.IOException;
import org.json.JSONObject;

final class SignaturePlacement {
    final int page;
    final float x, y, width;

    SignaturePlacement(int page, float x, float y, float width) {
        this.page = page;
        this.x = x;
        this.y = y;
        this.width = width;
    }

    static SignaturePlacement read(JSONObject report) {
        JSONObject value = report.optJSONObject("signature-placement");
        if (value == null) return null;
        return new SignaturePlacement(value.optInt("page"), (float) value.optDouble("x"),
                (float) value.optDouble("y"), (float) value.optDouble("width"));
    }

    JSONObject json() {
        JSONObject value = new JSONObject();
        ReportData.put(value, "page", page);
        ReportData.put(value, "x", x);
        ReportData.put(value, "y", y);
        ReportData.put(value, "width", width);
        return value;
    }

    SignaturePlacement fit(float pageWidth, float pageHeight, float aspect) {
        float size = Math.min(Math.min(pageWidth, pageHeight / aspect), Math.max(16, width));
        return new SignaturePlacement(page, Math.min(Math.max(0, x), pageWidth - size),
                Math.min(Math.max(0, y), pageHeight - size * aspect), size);
    }

    static Bitmap ink(File file) throws IOException {
        Bitmap original = BitmapFactory.decodeFile(file.getPath());
        if (original == null) throw new IOException("The signature could not be read.");
        int width = original.getWidth(), height = original.getHeight();
        int[] pixels = new int[width * height];
        original.getPixels(pixels, 0, width, 0, 0, width, height);
        original.recycle();
        int left = width, top = height, right = -1, bottom = -1;
        for (int i = 0; i < pixels.length; i++) {
            int pixel = pixels[i];
            int brightness = Math.min(Color.red(pixel), Math.min(Color.green(pixel), Color.blue(pixel)));
            int alpha = Color.alpha(pixel) * (255 - brightness) / 255;
            pixels[i] = alpha < 8 ? 0 : Color.argb(alpha, 16, 41, 56);
            if (pixels[i] == 0) continue;
            int x = i % width, y = i / width;
            left = Math.min(left, x);
            top = Math.min(top, y);
            right = Math.max(right, x);
            bottom = Math.max(bottom, y);
        }
        if (right < left) throw new IOException("The saved signature is blank. Capture it again.");
        return Bitmap.createBitmap(pixels, top * width + left, width, right - left + 1,
                bottom - top + 1, Bitmap.Config.ARGB_8888);
    }
}
