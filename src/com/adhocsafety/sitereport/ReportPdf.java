package com.adhocsafety.sitereport;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.graphics.pdf.PdfDocument;
import android.text.Layout;
import android.text.StaticLayout;
import android.text.TextPaint;
import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import org.json.JSONArray;
import org.json.JSONObject;

final class ReportPdf {
    private static final int WIDTH = 595, HEIGHT = 842, LEFT = 40, RIGHT = 555;
    private static final int TOP = 116, BOTTOM = 780, CONTENT = RIGHT - LEFT;
    private static final int INK = Color.BLACK;
    private static final int BLUE = Color.rgb(37, 76, 143);
    private static final int GREY = Color.rgb(208, 206, 206);
    private static final int RULE = Color.BLACK;
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
    private final PdfDocument document;
    private final Bitmap logo;
    private final Bitmap tickGlyph;
    private final Bitmap wordJobBlock;
    private final List<String[]> wordJobBoxes;
    private final int tickSize;
    private Bitmap signatureInk;
    private SignaturePlacement signaturePlacement;
    private SignaturePlacement defaultSignature;
    private boolean preview;
    private List<PreviewField> previewFields;
    private PdfDocument.Page page;
    private Canvas canvas;
    private int pageNumber;
    private float y;

    private String emergency = "";

    static void write(Context context, JSONObject data, File attachments, OutputStream output) throws IOException {
        write(context, data, attachments, output, false);
    }

    static SignaturePlacement write(Context context, JSONObject data, File attachments,
                                    OutputStream output, boolean preview) throws IOException {
        return write(context, data, attachments, output, preview, null);
    }

    static SignaturePlacement write(Context context, JSONObject data, File attachments,
                                    OutputStream output, boolean preview, List<PreviewField> fields) throws IOException {
        Bitmap logo;
        try (InputStream stream = context.getAssets().open("adhoc-logo.png")) {
            logo = BitmapFactory.decodeStream(stream);
        }
        Bitmap tickGlyph;
        try (InputStream stream = context.getAssets().open("word-tick.png")) {
            tickGlyph = BitmapFactory.decodeStream(stream);
        }
        Bitmap jobBlock;
        try (InputStream stream = context.getAssets().open("word-job-block.png")) {
            jobBlock = BitmapFactory.decodeStream(stream);
        }
        List<String[]> jobBoxes = new ArrayList<>();
        try (BufferedReader reader = new BufferedReader(new InputStreamReader(
                context.getAssets().open("word-job-boxes.csv"), java.nio.charset.StandardCharsets.US_ASCII))) {
            String line;
            while ((line = reader.readLine()) != null) jobBoxes.add(line.split(","));
        }
        PdfDocument document = new PdfDocument();
        String signature = ReportData.text(data, "signature");
        Bitmap ink = null;
        try {
            ReportPdf report = new ReportPdf(document, logo, tickGlyph, jobBlock, jobBoxes, tickSetting(context));
            report.emergency = context.getSharedPreferences("export", Context.MODE_PRIVATE)
                    .getString("emergency", "").trim();
            if (!signature.isEmpty()) ink = SignaturePlacement.ink(new File(attachments, signature));
            report.signatureInk = ink;
            report.signaturePlacement = SignaturePlacement.read(data);
            report.preview = preview;
            report.previewFields = fields;
            try {
                report.writeReport(data, attachments);
            } finally {
                report.finishPage();
            }
            document.writeTo(output);
            return report.defaultSignature;
        } finally {
            document.close();
            if (logo != null) logo.recycle();
            if (tickGlyph != null) tickGlyph.recycle();
            if (jobBlock != null) jobBlock.recycle();
            if (ink != null) ink.recycle();
        }
    }

    static int tickSetting(Context context) {
        return Math.max(0, Math.min(2, context.getSharedPreferences("export", Context.MODE_PRIVATE)
                .getInt("tick-size", 1)));
    }

    private ReportPdf(PdfDocument document, Bitmap logo, Bitmap tickGlyph, Bitmap jobBlock,
                      List<String[]> jobBoxes, int tickSize) {
        this.document = document;
        this.logo = logo;
        this.tickGlyph = tickGlyph;
        this.wordJobBlock = jobBlock;
        this.wordJobBoxes = jobBoxes;
        this.tickSize = tickSize;
    }

    private void writeReport(JSONObject data, File attachments) throws IOException {
        startPage(false);
        fixedForm(data);
        List<String> entries = new ArrayList<>();
        JSONArray remarks = data.optJSONArray("comments");
        if (remarks != null) {
            for (int i = 0; i < remarks.length(); i++) entries.add(remarks.optString(i).trim());
        }
        heading("Work to be carried out and remarks");
        int remarkRows = entries.isEmpty() ? 5 : entries.size();
        for (int index = 0; index < remarkRows; index++) {
            String value = index < entries.size() ? entries.get(index) : "";
            editableCells(new String[]{value}, new int[]{CONTENT}, Color.WHITE, true, 11,
                    new String[][]{{"r:" + index}});
        }
        List<String[]> existing = materialRows(data.optJSONArray("Material existing"));
        List<String[]> required = materialRows(data.optJSONArray("Material required"));
        List<String[]> replaced = materialRows(data.optJSONArray("Material replaced"));
        boolean hasExisting = existing.stream().anyMatch(row -> !row[0].isEmpty());
        boolean hasRequiredOrReplaced = required.stream().anyMatch(row -> !row[0].isEmpty())
                || replaced.stream().anyMatch(row -> !row[0].isEmpty());
        if (hasExisting) {
            int split = (existing.size() + 1) / 2;
            if (!hasRequiredOrReplaced) split = Math.min(existing.size(), Math.max(5, split));
            materials("Material Existing", existing.subList(0, split),
                    "Material Existing", existing.subList(split, existing.size()), !hasRequiredOrReplaced);
        }
        if (hasRequiredOrReplaced || !hasExisting) {
            materials("Material Required", required, "Material Replaced", replaced,
                    hasRequiredOrReplaced && !hasExisting);
        }
        signoff(data);
        JSONArray photos = data.optJSONArray("photos");
        if (photos != null) {
            for (int i = 0; i < photos.length(); i++) {
                Bitmap photo = loadImage(attachments, photos.optString(i));
                try {
                    finishPage();
                    startPage(true);
                    image(photo, LEFT, TOP + 23, CONTENT, BOTTOM - TOP - 23);
                    finishPage();
                } finally {
                    photo.recycle();
                }
            }
        }
    }

    private void fixedForm(JSONObject data) {
        String[] date = {field(data, "Date", "Report date"), field(data, "S No.", "Serial number")};
        editableCells(date, new int[]{CONTENT * 2 / 3, CONTENT - CONTENT * 2 / 3}, Color.WHITE, false, 11,
                new String[][]{{"f:Report date"}, {"f:Serial number"}});
        String[] labels = {"Client Name", "Facility / Building Name", "Type of Facility", "Location"};
        for (int i = 0; i < labels.length; i++) {
            String key = ReportData.DETAILS[i + 2];
            editableCells(new String[]{labels[i], ReportData.text(data, key)},
                    new int[]{170, CONTENT - 170}, Color.WHITE, true, 11, new String[][]{null, {"f:" + key}});
        }
        drawWordJobBlock(data);
    }

    private void drawWordJobBlock(JSONObject data) {
        float scale = (float) CONTENT / wordJobBlock.getWidth();
        float height = wordJobBlock.getHeight() * scale;
        ensureSpace(height);
        float top = y;
        canvas.drawBitmap(wordJobBlock, null, new RectF(LEFT, top, RIGHT, top + height), paint);
        JSONObject checks = data.optJSONObject("checks");
        for (String[] box : wordJobBoxes) {
                float x = LEFT + Float.parseFloat(box[1]) * scale;
                float bottom = top + Float.parseFloat(box[2]) * scale;
                float boxWidth = Float.parseFloat(box[3]) * scale;
                hit("c:" + box[0], x - 4, bottom - boxWidth - 3, x + boxWidth + 4, bottom + 3);
                if (checks == null || !checks.optBoolean(box[0]) || tickGlyph == null) continue;
                float width = (1.18f + tickSize * 0.19f) * boxWidth;
                float tickHeight = width * tickGlyph.getHeight() / tickGlyph.getWidth();
                canvas.drawBitmap(tickGlyph, null,
                        new RectF(x, bottom - tickHeight, x + width, bottom), paint);
        }
        // Positions below use the reference PDF's coordinates, relative to the cropped block.
        List<String[]> spill = new ArrayList<>();
        wordField(data, spill, "Make", 82, 240, 545, top, scale, false);
        wordField(data, spill, "No. of zones", 111, 153, 505, top, scale, true);
        wordField(data, spill, "Loops", 190, 236, 505, top, scale, true);
        wordField(data, spill, "Monitoring brand", 86, 124, 435, top, scale, false);
        wordField(data, spill, "Non-monitoring brand", 171, 240, 435, top, scale, false);
        wordField(data, spill, "Pump specs", 306, 370, 427, top, scale, false);
        wordField(data, spill, "AMC ref. no.", 443, 557, 427, top, scale, false);
        wordField(data, spill, "Other systems or details", 417, 557, 455, top, scale, false);
        y += height;
        for (String[] extra : spill) row(extra, new int[]{170, CONTENT - 170}, true);
    }

    private void wordField(JSONObject data, List<String[]> spill, String key, float left,
                           float right, float baseline, float top, float scale, boolean clearDots) {
        if (!ReportData.detailEnabled(data, key)) return;
        String value = ReportData.text(data, key);
        float x = LEFT + (left * 4 - 173) * scale;
        float end = LEFT + (right * 4 - 173) * scale;
        float baselineY = top + ((841.92f - baseline) * 4 - 864) * scale;
        hit("f:" + key, x - 1, baselineY - 10, end, baselineY + 3);
        if (value.isEmpty()) return;
        paint.setTypeface(Typeface.create("sans-serif", Typeface.NORMAL));
        paint.setTextSize(9.5f);
        float fitted = 9.5f * Math.min(1, (end - x) / Math.max(1, paint.measureText(value)));
        if (fitted < 7 || value.contains("\n")) {
            spill.add(new String[]{key, value});
            return;
        }
        if (clearDots) rect(x - 1, baselineY - 8, end + 1, baselineY + 1, Color.WHITE);
        text(value, x, baselineY, fitted, INK, false);
    }

    private String field(JSONObject data, String label, String key) {
        return label + ": " + ReportData.text(data, key);
    }

    private void signoff(JSONObject data) {
        String[][] fields = {ReportData.TECH_FIELDS, ReportData.ENG_FIELDS, ReportData.CLIENT_FIELDS};
        String[] titles = {"Prepared by Technician", "Checked & Verified by Engineer", "Acknowledge / Accept"};
        String[] labels = {"Name", "Mob", "Date"};
        List<String> headings = new ArrayList<>();
        List<String> values = new ArrayList<>();
        for (int i = 0; i < fields.length; i++) {
            headings.add(titles[i]);
            List<String> lines = new ArrayList<>();
            for (int field = 0; field < labels.length; field++) {
                lines.add(field(data, labels[field], fields[i][field]));
            }
            values.add(String.join("\n", lines));
        }
        if (headings.isEmpty()) return;
        y += 3;
        ensureSpace(signatureInk == null ? 89 : 135);
        int[] widths = new int[headings.size()];
        Arrays.fill(widths, CONTENT / widths.length);
        widths[widths.length - 1] += CONTENT % widths.length;
        cells(headings.toArray(new String[0]), widths, GREY, true);
        String[][] signoffTargets = new String[fields.length][];
        for (int i = 0; i < fields.length; i++) {
            signoffTargets[i] = new String[]{"f:" + fields[i][0], "f:" + fields[i][1], "f:" + fields[i][2]};
        }
        editableCells(values.toArray(new String[0]), widths, Color.WHITE, true, 11, signoffTargets);
        if (signatureInk == null) return;
        float aspect = (float) signatureInk.getHeight() / signatureInk.getWidth();
        float width = Math.min(widths[widths.length - 1] - 12, Math.min(132, 43 / aspect));
        defaultSignature = new SignaturePlacement(pageNumber - 1,
                RIGHT - (widths[widths.length - 1] + width) / 2f, y + 5, width).fit(WIDTH, HEIGHT, aspect);
    }

    private Bitmap loadImage(File directory, String filename) throws IOException {
        Bitmap bitmap = BitmapFactory.decodeFile(new File(directory, filename).getPath());
        if (bitmap == null) throw new IOException("An attachment could not be read. Remove it and add it again.");
        return bitmap;
    }

    private void startPage(boolean photo) {
        page = document.startPage(new PdfDocument.PageInfo.Builder(WIDTH, HEIGHT, ++pageNumber).create());
        canvas = page.getCanvas();
        canvas.drawColor(Color.WHITE);
        if (logo != null) image(logo, LEFT, 24, 175, 44);
        text("www.adhocsafety.com", LEFT + 30, 74, 10, INK, false);
        rect(365, 21, RIGHT, 79, Color.rgb(245, 246, 247));
        text("Warehouse 144, Ar Raha St,", 367, 31, 10, INK, false);
        text("Oppst. To Hebeipal Pipes Trading,", 367, 44, 10, INK, false);
        text("Musaffah-M3, Abudhabi", 367, 57, 10, INK, false);
        if (!emergency.isEmpty()) text("EMERGENCY CONTACT: " + emergency, 367, 72, 10, Color.RED, true);
        if (!photo) center("SITE / SERVICE REPORT", LEFT, RIGHT, 105, 13, true);
        rect(LEFT, 802, RIGHT, 802.6f, BLUE);
        text("Contact: +971 2 449 6441", LEFT + 12, 816, 9, BLUE, false);
        text("ADHOC FIRE & SAFETY SYSTEM", 227, 816, 9, BLUE, true);
        text("E-mail: info@adhocsafety.com", 426, 816, 9, BLUE, false);
        y = TOP;
    }

    private void finishPage() {
        if (page == null) return;
        SignaturePlacement placement = signaturePlacement == null ? defaultSignature : signaturePlacement;
        if (!preview && signatureInk != null && placement != null && placement.page == pageNumber - 1) {
            float aspect = (float) signatureInk.getHeight() / signatureInk.getWidth();
            placement = placement.fit(WIDTH, HEIGHT, aspect);
            canvas.drawBitmap(signatureInk, null, new RectF(placement.x, placement.y,
                    placement.x + placement.width, placement.y + placement.width * aspect), paint);
        }
        document.finishPage(page);
        page = null;
    }

    private boolean ensureSpace(float height) {
        if (y + height <= BOTTOM) return false;
        finishPage();
        startPage(false);
        return true;
    }

    private void heading(String title) {
        ensureSpace(46);
        y += 2;
        rect(LEFT, y, RIGHT, y + 20, GREY);
        border(LEFT, y, RIGHT, y + 20);
        text(title.toUpperCase(java.util.Locale.ROOT), LEFT + 6, y + 14, 11, INK, true);
        y += 20;
    }

    private StaticLayout layout(String value, int width, int size) {
        TextPaint body = new TextPaint(Paint.ANTI_ALIAS_FLAG);
        body.setTextSize(size);
        body.setColor(INK);
        return StaticLayout.Builder.obtain(value, 0, value.length(), body, width)
                .setAlignment(Layout.Alignment.ALIGN_NORMAL).setIncludePad(false).build();
    }

    private void paragraph(String value) {
        row(new String[]{value}, new int[]{CONTENT}, true);
    }

    private void row(String[] values, int[] widths, boolean ruled) {
        cells(values, widths, Color.WHITE, ruled);
    }

    private void cells(String[] values, int[] widths, int fill, boolean ruled) {
        cells(values, widths, fill, ruled, 11);
    }

    private void cells(String[] values, int[] widths, int fill, boolean ruled, int size) {
        editableCells(values, widths, fill, ruled, size, null);
    }

    private void editableCells(String[] values, int[] widths, int fill, boolean ruled, int size,
                               String[][] targets) {
        StaticLayout[] columns = new StaticLayout[values.length];
        int count = 1;
        for (int i = 0; i < values.length; i++) {
            columns[i] = layout(values[i], widths[i] - 12, size);
            count = Math.max(count, columns[i].getLineCount());
        }
        int largeLine = size <= 9 ? 15 : 17;
        for (StaticLayout column : columns) {
            for (int line = 0; line < column.getLineCount(); line++) {
                largeLine = Math.max(largeLine, column.getLineBottom(line) - column.getLineTop(line) + 2);
            }
        }
        if (count * largeLine + 3 <= BOTTOM - TOP) ensureSpace(count * largeLine + 3);
        for (int line = 0; line < count; line++) {
            ensureSpace(largeLine + 3);
            int x = LEFT;
            for (int i = 0; i < columns.length; i++) {
                int right = x + widths[i];
                rect(x, y, right, y + largeLine, fill);
                if (ruled) {
                    rect(x, y, x + 0.5f, y + largeLine, RULE);
                    rect(right - 0.5f, y, right, y + largeLine, RULE);
                    if (line == 0) rect(x, y, right, y + 0.5f, RULE);
                    if (line == count - 1) rect(x, y + largeLine - 0.5f, right, y + largeLine, RULE);
                }
                if (line < columns[i].getLineCount()) drawLine(columns[i], line, x + 6, y + 2);
                if (targets != null && targets[i] != null) {
                    int target = 0;
                    int start = line < columns[i].getLineCount() ? columns[i].getLineStart(line) : values[i].length();
                    for (int pos = 0; pos < start; pos++) if (values[i].charAt(pos) == '\n') target++;
                    hit(targets[i][Math.min(targets[i].length - 1, target)], x + 1, y + 1, right - 1, y + largeLine - 1);
                }
                x = right;
            }
            y += largeLine;
        }
    }

    private void hit(String id, float left, float top, float right, float bottom) {
        if (previewFields != null && id != null) previewFields.add(new PreviewField(pageNumber - 1, id, left, top, right, bottom));
    }

    private void drawLine(StaticLayout layout, int line, int left, float top) {
        int height = layout.getLineBottom(line) - layout.getLineTop(line);
        canvas.save();
        canvas.clipRect(left, top, left + layout.getWidth(), top + height);
        canvas.translate(left, top - layout.getLineTop(line));
        layout.draw(canvas);
        canvas.restore();
    }

    private List<String[]> materialRows(JSONArray entries) {
        List<String[]> rows = new ArrayList<>();
        if (entries == null) return rows;
        int serial = 0;
        for (int i = 0; i < entries.length(); i++) {
            JSONObject entry = entries.optJSONObject(i);
            if (entry == null) continue;
            String description = ReportData.text(entry, "description");
            String quantity = ReportData.text(entry, "quantity");
            String remark = ReportData.text(entry, "remark");
            if (quantity.matches("[0-9]")) quantity = "0" + quantity;
            boolean empty = description.isEmpty() && quantity.isEmpty() && remark.isEmpty();
            rows.add(new String[]{empty ? "" : Integer.toString(++serial), description, quantity, remark,
                    Integer.toString(i)});
        }
        return rows;
    }

    private void materials(String first, List<String[]> left, String second, List<String[]> right,
                           boolean padNumberedRows) {
        boolean paired = !second.isEmpty();
        int[] widths = paired ? new int[]{40, 111, 35, 71, 40, 111, 35, 72}
                              : new int[]{42, 233, 50, 190};
        String[] headings = paired ? new String[]{"Sl. No", "Description", "Qty", "Remark",
                "Sl. No", "Description", "Qty", "Remark"}
                : new String[]{"Sl. No", "Description", "Qty", "Remark"};
        ensureSpace(65);
        materialHeading(first, second);
        cells(headings, widths, GREY, true, 9);
        int count = Math.max(left.size(), right.size());
        if (padNumberedRows) count = Math.max(5, count);
        if (count == 0) count = 5;
        for (int index = 0; index < count; index++) {
            String[] values = new String[widths.length];
            Arrays.fill(values, "");
            if (index < left.size()) System.arraycopy(left.get(index), 0, values, 0, 4);
            if (paired && index < right.size()) System.arraycopy(right.get(index), 0, values, 4, 4);
            if (padNumberedRows) {
                values[0] = Integer.toString(index + 1);
                if (paired) values[4] = Integer.toString((first.equals(second) ? count : 0) + index + 1);
            }
            if (ensureSpace(20 * lineCount(values, widths))) {
                materialHeading(first, second);
                cells(headings, widths, GREY, true, 9);
            }
            String[][] targets = new String[widths.length][];
            materialTargets(targets, 0, first, index < left.size() ? left.get(index)[4] : "-1");
            if (paired) materialTargets(targets, 4, second, index < right.size() ? right.get(index)[4] : "-1");
            editableCells(values, widths, Color.WHITE, true, 9, targets);
        }
    }

    private void materialTargets(String[][] targets, int offset, String title, String index) {
        String type = "Material " + title.substring("Material ".length()).toLowerCase(java.util.Locale.ROOT);
        String[] fields = {"description", "quantity", "remark"};
        for (int i = 0; i < fields.length; i++) {
            targets[offset + i + 1] = new String[]{"m:" + type + ":" + index + ":" + fields[i]};
        }
    }

    private int lineCount(String[] values, int[] widths) {
        int count = 1;
        for (int i = 0; i < values.length; i++) {
            count = Math.max(count, layout(values[i], widths[i] - 12, 9).getLineCount());
        }
        return count;
    }

    private void materialHeading(String first, String second) {
        y += 2;
        int split = second.isEmpty() || first.equals(second) ? RIGHT : LEFT + CONTENT / 2;
        materialBand(first, LEFT, split);
        if (split < RIGHT) materialBand(second, split, RIGHT);
        y += 20;
    }

    private void materialBand(String title, int left, int right) {
        int fill = title.endsWith("Replaced") ? Color.rgb(251, 228, 213) : Color.rgb(217, 226, 243);
        rect(left, y, right, y + 20, fill);
        border(left, y, right, y + 20);
        center(title, left, right, y + 14, 11, true);
    }

    private void image(Bitmap bitmap, float left, float top, float width, float height) {
        float scale = Math.min(width / bitmap.getWidth(), height / bitmap.getHeight());
        float targetWidth = bitmap.getWidth() * scale;
        float targetHeight = bitmap.getHeight() * scale;
        float x = left + (width - targetWidth) / 2;
        float y = top + (height - targetHeight) / 2;
        canvas.drawBitmap(bitmap, (Rect) null, new RectF(x, y, x + targetWidth, y + targetHeight), paint);
    }

    private void text(String value, float x, float baseline, float size, int color, boolean bold) {
        paint.setColor(color);
        paint.setTextSize(size);
        paint.setTypeface(Typeface.create("sans-serif", bold ? Typeface.BOLD : Typeface.NORMAL));
        canvas.drawText(value, x, baseline, paint);
    }

    private void rect(float left, float top, float right, float bottom, int color) {
        paint.setColor(color);
        canvas.drawRect(left, top, right, bottom, paint);
    }

    private void border(float left, float top, float right, float bottom) {
        rect(left, top, right, top + 0.5f, RULE);
        rect(left, bottom - 0.5f, right, bottom, RULE);
        rect(left, top, left + 0.5f, bottom, RULE);
        rect(right - 0.5f, top, right, bottom, RULE);
    }

    private void center(String value, float left, float right, float baseline, float size, boolean bold) {
        paint.setTextAlign(Paint.Align.CENTER);
        text(value, (left + right) / 2, baseline, size, INK, bold);
        paint.setTextAlign(Paint.Align.LEFT);
    }
}

