package com.adhocsafety.sitereport;

import android.app.Activity;
import android.app.Dialog;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.pdf.PdfRenderer;
import android.os.ParcelFileDescriptor;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;
import java.io.File;
import java.io.IOException;
import java.util.List;
import java.util.function.BiConsumer;
import java.util.function.Consumer;

final class PdfPreview extends Dialog {
    private final File file;
    private final PdfRenderer renderer;
    private final Bitmap ink;
    private final List<PreviewField> fields;
    private final BiConsumer<String, PdfPreview> edit;
    private final PageView preview;
    private final TextView pageLabel;
    private final Button previous, next, place;
    private final android.util.LruCache<Integer, Bitmap> pages = new android.util.LruCache<>(3);
    private int index, pageWidth, pageHeight;
    private SignaturePlacement placement;
    private final LinearLayout moves, instructions;
    private boolean editingInk, manual;
    private final SignaturePlacement clientSlot;

    PdfPreview(Activity activity, File file, Bitmap ink, SignaturePlacement saved,
               SignaturePlacement defaultPlacement, Consumer<SignaturePlacement> remember,
               Runnable onSave, List<PreviewField> fields, int initialPage,
               BiConsumer<String, PdfPreview> edit) throws IOException {
        super(activity, android.R.style.Theme_Material_Light_NoActionBar);
        this.file = file;
        clientSlot = defaultPlacement;
        this.ink = ink;
        this.fields = fields;
        this.edit = edit;
        ParcelFileDescriptor source = ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY);
        try {
            renderer = new PdfRenderer(source);
        } catch (IOException | RuntimeException error) {
            source.close();
            throw error;
        }
        placement = saved != null && saved.page >= 0 && saved.page < renderer.getPageCount() ? saved : defaultPlacement;
        manual = saved != null && placement == saved;
        LinearLayout root = new LinearLayout(activity);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(Color.rgb(239, 244, 243));
        root.setPadding(dp(10), dp(8), dp(10), dp(8));
        if (android.os.Build.VERSION.SDK_INT >= 30) {
            getWindow().setDecorFitsSystemWindows(false);
            root.setOnApplyWindowInsetsListener((view, insets) -> {
                android.graphics.Insets bars = insets.getInsets(android.view.WindowInsets.Type.systemBars()
                        | android.view.WindowInsets.Type.displayCutout());
                view.setPadding(dp(10) + bars.left, dp(8) + bars.top,
                        dp(10) + bars.right, dp(8) + bars.bottom);
                return insets;
            });
        }

        TextView heading = new TextView(activity);
        heading.setText("Report preview");
        heading.setTextSize(21);
        heading.setTextColor(Color.BLACK);
        android.widget.FrameLayout toolbar = new android.widget.FrameLayout(activity);
        root.addView(toolbar, new LinearLayout.LayoutParams(-1, -2));
        instructions = new LinearLayout(activity);
        instructions.setOrientation(LinearLayout.VERTICAL);
        toolbar.addView(instructions, new android.widget.FrameLayout.LayoutParams(-1, -2));
        instructions.addView(heading);
        TextView editHint = new TextView(activity);
        editHint.setText("Tap a field or signature to edit. Pinch to zoom.");
        instructions.addView(editHint);
        LinearLayout nav = new LinearLayout(activity);
        nav.setGravity(Gravity.CENTER_VERTICAL);
        previous = button("Previous", () -> showPage(index - 1));
        next = button("Next", () -> showPage(index + 1));
        pageLabel = new TextView(activity);
        pageLabel.setGravity(Gravity.CENTER);
        nav.addView(previous);
        nav.addView(pageLabel, new LinearLayout.LayoutParams(0, -2, 1));
        nav.addView(next);
        root.addView(nav);

        preview = new PageView(activity);
        root.addView(preview, new LinearLayout.LayoutParams(-1, 0, 1));

        place = button("Move signature to this page", this::placeOnPage);
        moves = new LinearLayout(activity);
        toolbar.addView(moves, new android.widget.FrameLayout.LayoutParams(-1, -2));
        moves.setVisibility(View.INVISIBLE);
        if (ink != null) {
            place.setText("Move here");
            moves.addView(place, new LinearLayout.LayoutParams(0, -2, 1));
            moves.addView(button("Move to last page", () -> {
                showPage(renderer.getPageCount() - 1);
                placeOnPage();
            }), new LinearLayout.LayoutParams(0, -2, 1));

        }

        LinearLayout actions = new LinearLayout(activity);
        actions.addView(button("Add row", () -> edit.accept("add", this)),
                new LinearLayout.LayoutParams(0, -2, 1));
        actions.addView(button("Edit report", () -> {
            remember.accept(currentPlacement());
            dismiss();
        }), new LinearLayout.LayoutParams(0, -2, 1));
        actions.addView(button("Save PDF", () -> {
            remember.accept(currentPlacement());
            dismiss();
            onSave.run();
        }), new LinearLayout.LayoutParams(0, -2, 1));
        root.addView(actions);
        setContentView(root);
        root.requestApplyInsets();
        setOnDismissListener(ignored -> {
            preview.removeCallbacks(preview.autoScroll);
            renderer.close();
            pages.evictAll();
            if (ink != null) ink.recycle();
            file.delete();
        });
        showPage(Math.max(0, Math.min(initialPage, renderer.getPageCount() - 1)));
    }

    int currentPage() { return index; }

    SignaturePlacement currentPlacement() { return manual ? placement : null; }

    private void editInk(boolean selected) {
        editingInk = selected;
        instructions.setVisibility(selected ? View.INVISIBLE : View.VISIBLE);
        moves.setVisibility(selected ? View.VISIBLE : View.INVISIBLE);
        preview.invalidate();
    }

    float[] viewport() { return new float[]{preview.zoom, preview.panX, preview.panY}; }

    void restoreViewport(int page, float[] viewport) {
        if (page != index || viewport == null) return;
        preview.zoom = viewport[0];
        preview.panX = viewport[1];
        preview.pending = -1;
        preview.panY = viewport[2];
        preview.invalidate();
    }

    private int dp(int value) {
        return Math.round(value * getContext().getResources().getDisplayMetrics().density);
    }

    private Button button(String title, Runnable action) {
        Button view = new Button(getContext());
        view.setText(title);
        view.setAllCaps(false);
        view.setOnClickListener(ignored -> action.run());
        return view;
    }

    private float aspect() { return (float) ink.getHeight() / ink.getWidth(); }

    private void showPage(int requested) {
        if (requested < 0 || requested >= renderer.getPageCount()) return;
        if (pageWidth == 0) {
            try (PdfRenderer.Page source = renderer.openPage(0)) {
                pageWidth = source.getWidth();
                pageHeight = source.getHeight();
            }
        }
        selectPage(requested);
        preview.fitPage();
        preview.pending = requested;
    }

    private Bitmap render(int number) {
        Bitmap bitmap = pages.get(number);
        if (bitmap == null) {
            try (PdfRenderer.Page source = renderer.openPage(number)) {
                bitmap = Bitmap.createBitmap(pageWidth * 2, pageHeight * 2, Bitmap.Config.ARGB_8888);
                bitmap.eraseColor(Color.WHITE);
                source.render(bitmap, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY);
                pages.put(number, bitmap);
            }
        }
        return bitmap;
    }

    private void selectPage(int number) {
        index = number;
        pageLabel.setText("Page " + (index + 1) + " of " + renderer.getPageCount());
        previous.setEnabled(index > 0);
        next.setEnabled(index + 1 < renderer.getPageCount());
        updatePlacementControls();
    }

    private void placeOnPage() {
        float width = placement == null ? 110 : placement.width;
        if (clientSlot != null && clientSlot.page == index) {
            placement = clientSlot;
        } else {
            placement = new SignaturePlacement(index, (pageWidth - width) / 2f,
                    (pageHeight - width * aspect()) / 2f, width).fit(pageWidth, pageHeight, aspect());
        }
        manual = placement != clientSlot;
        updatePlacementControls();
        preview.invalidate();
    }

    private void updatePlacementControls() {
        boolean here = ink != null && placement != null && placement.page == index;
        place.setEnabled(ink != null && !here);
        if (here && manual) {
            placement = placement.fit(pageWidth, pageHeight, aspect());
        }
    }

    private final class PageView extends View {
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
        private final RectF paper = new RectF(), signature = new RectF();
        private float scale, offsetX, offsetY;
        private boolean dragging;
        private boolean panning;
        private boolean pinched;
        private boolean scalingSignature;
        private float downX, downY;
        private float zoom = 1f, panX, panY, startPanX, startPanY;
        private float pinchSpan;
        private int pending = -1;
        private float dragX, dragY;

        private float stride() { return (pageHeight + 10) * scale; }

        private int pageAt(float screenY) {
            return Math.max(0, Math.min(renderer.getPageCount() - 1,
                    (int) ((screenY - panY + 5 * scale) / stride())));
        }

        private void moveInk() {
            manual = true;
            int number = pageAt(dragY);
            placement = new SignaturePlacement(number, (dragX - offsetX - paper.left) / scale,
                    (dragY - offsetY - panY - number * stride()) / scale, placement.width)
                    .fit(pageWidth, pageHeight, aspect());
            updatePlacementControls();
            invalidate();
        }

        private final Runnable autoScroll = new Runnable() {
            public void run() {
                if (!dragging || !isAttachedToWindow()) return;
                float before = panY;
                if (dragY < dp(48)) panY += dp(9);
                else if (dragY > getHeight() - dp(48)) panY -= dp(9);
                clampPan(pageWidth * scale, pageHeight * scale);
                if (panY != before) {
                    moveInk();
                    postOnAnimation(this);
                }
            }
        };

        PageView(Activity context) {
            super(context);
            setContentDescription("Editable report preview. Tap fields and checkboxes to edit.");
        }

        @Override protected void onDraw(Canvas canvas) {
            if (getWidth() == 0 || getHeight() == 0 || pageWidth == 0) return;
            scale = baseScale() * zoom;
            float width = pageWidth * scale, height = pageHeight * scale;
            if (pending >= 0) {
                panY = -pending * stride();
                pending = -1;
            }
            clampPan(width, height);
            int current = pageAt(getHeight() / 2f);
            if (current != index) selectPage(current);
            float left = (getWidth() - width) / 2 + panX;
            signature.setEmpty();
            canvas.drawColor(Color.rgb(244, 246, 247));
            for (int number = pageAt(0); number <= pageAt(getHeight()); number++) {
                float top = panY + number * stride();
                paper.set(left, top, left + width, top + height);
                drawSheet(canvas, number, left, top);
            }
        }

        private void drawSheet(Canvas canvas, int number, float left, float top) {
            paint.setAlpha(255);
            canvas.drawBitmap(render(number), null, paper, paint);
            paint.setColor(Color.argb(52, 0, 112, 96));
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(0.65f);
            for (PreviewField field : fields) {
                if (field.page != number || field.id.startsWith("c:")) continue;
                RectF bounds = field.bounds;
                canvas.drawRect(left + bounds.left * scale, top + bounds.top * scale,
                        left + bounds.right * scale, top + bounds.bottom * scale, paint);
            }
            paint.setStyle(Paint.Style.FILL);
            paint.setAlpha(255);
            if (ink == null || placement == null || placement.page != number) return;
            float x = left + placement.x * scale, y = top + placement.y * scale;
            float size = placement.width * scale;
            signature.set(x, y, x + size, y + size * aspect());
            canvas.drawBitmap(ink, null, signature, paint);
            if (!editingInk) return;
            paint.setColor(Color.rgb(0, 112, 96));
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(dp(1));
            canvas.drawRect(signature, paint);
            paint.setStyle(Paint.Style.FILL);
        }

        private float baseScale() {
            if (pageWidth == 0 || pageHeight == 0) return 0;
            return (float) getWidth() / pageWidth;
        }

        private void clampPan(float width, float height) {
            float rangeX = Math.max(0, (width - getWidth()) / 2);
            float rangeY = Math.max(0, (renderer.getPageCount() - 1) * stride() + height - getHeight());
            panX = Math.max(-rangeX, Math.min(rangeX, panX));
            panY = Math.max(-rangeY, Math.min(0, panY));
        }

        private void zoomBy(float factor, float focusX, float focusY) {
            float nextZoom = Math.max(1f, Math.min(4f, zoom * factor));
            if (nextZoom < 1.01f) nextZoom = 1f;
            float ratio = nextZoom / zoom;
            panX = (focusX - getWidth() / 2f) * (1 - ratio) + panX * ratio;
            panY = focusY * (1 - ratio) + panY * ratio;
            zoom = nextZoom;
            invalidate();
        }

        private void fitPage() {
            zoom = 1f;
            panX = 0;
            panY = 0;
            invalidate();
        }

        private float span(MotionEvent event) {
            return Math.max(1f, (float) Math.hypot(event.getX(1) - event.getX(0), event.getY(1) - event.getY(0)));
        }

        @Override public boolean onTouchEvent(MotionEvent event) {
            int action = event.getActionMasked();
            if (action == MotionEvent.ACTION_DOWN) pinched = false;
            if (action == MotionEvent.ACTION_POINTER_DOWN && event.getPointerCount() == 2) {
                pinched = true;
                dragging = false;
                pinchSpan = span(event);
                float x = (event.getX(0) + event.getX(1)) / 2;
                float y = (event.getY(0) + event.getY(1)) / 2;
                scalingSignature = editingInk && placement != null && signature.contains(x, y);
                return true;
            }
            if (pinched) {
                if (action == MotionEvent.ACTION_MOVE && event.getPointerCount() == 2 && pinchSpan > 0) {
                    float nextSpan = span(event);
                    float factor = nextSpan / pinchSpan;
                    pinchSpan = nextSpan;
                    if (scalingSignature) {
                        manual = true;
                        float width = Math.max(16, Math.min(241, placement.width * factor));
                        float x = placement.x + (placement.width - width) / 2;
                        float y = placement.y + (placement.width - width) * aspect() / 2;
                        placement = new SignaturePlacement(placement.page, x, y, width).fit(pageWidth, pageHeight, aspect());
                        updatePlacementControls();
                        invalidate();
                    } else {
                        zoomBy(factor, (event.getX(0) + event.getX(1)) / 2,
                                (event.getY(0) + event.getY(1)) / 2);
                    }
                }
                return true;
            }
            switch (event.getActionMasked()) {
                case MotionEvent.ACTION_DOWN:
                    if (scale <= 0) return false;
                    downX = event.getX();
                    downY = event.getY();
                    dragging = editingInk && signature.contains(event.getX(), event.getY());
                    panning = false;
                    startPanX = panX;
                    startPanY = panY;
                    if (dragging) {
                        offsetX = event.getX() - signature.left;
                        offsetY = event.getY() - signature.top;
                    }
                    return true;
                case MotionEvent.ACTION_MOVE:
                    if (!dragging) {
                        float dx = event.getX() - downX, dy = event.getY() - downY;
                        if (panning || Math.hypot(dx, dy) >= dp(8)) {
                            panning = true;
                            panX = startPanX + dx;
                            panY = startPanY + dy;
                            clampPan(pageWidth * scale, pageHeight * scale);
                            invalidate();
                        }
                        return true;
                    }
                    dragX = event.getX();
                    dragY = event.getY();
                    moveInk();
                    removeCallbacks(autoScroll);
                    postOnAnimation(autoScroll);
                    return true;
                case MotionEvent.ACTION_UP:
                    if (!dragging && !panning && Math.hypot(event.getX() - downX, event.getY() - downY) < dp(12)) {
                        if (editingInk || signature.contains(event.getX(), event.getY())) {
                            editInk(!editingInk);
                            return true;
                        }
                        int tapped = pageAt(event.getY());
                        float x = (event.getX() - paper.left) / scale;
                        float y = (event.getY() - panY - tapped * stride()) / scale;
                        for (PreviewField field : fields) {
                            if (field.page == tapped && field.bounds.contains(x, y)) {
                                edit.accept(field.id, PdfPreview.this);
                                break;
                            }
                        }
                    }
                    dragging = false;
                    return true;
                case MotionEvent.ACTION_CANCEL:
                    dragging = false;
                    return true;
                default:
                    return super.onTouchEvent(event);
            }
        }
    }
}
