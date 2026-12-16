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
    private Bitmap page;
    private int index, pageWidth, pageHeight;
    private SignaturePlacement placement;

    PdfPreview(Activity activity, File file, Bitmap ink, SignaturePlacement saved,
               SignaturePlacement defaultPlacement, Consumer<SignaturePlacement> remember,
               Runnable onSave, List<PreviewField> fields, int initialPage,
               BiConsumer<String, PdfPreview> edit) throws IOException {
        super(activity, android.R.style.Theme_Material_Light_NoActionBar);
        this.file = file;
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
        root.addView(heading);
        TextView editHint = new TextView(activity);
        editHint.setText("Tap fields to edit. Pinch the page to zoom.");
        root.addView(editHint);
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
        if (ink != null) {
            root.addView(place);
            TextView hint = new TextView(activity);
            hint.setText("Drag the signature to move it. Pinch it to resize.");
            root.addView(hint);
        }

        LinearLayout actions = new LinearLayout(activity);
        actions.addView(button("Add row", () -> edit.accept("add", this)),
                new LinearLayout.LayoutParams(0, -2, 1));
        actions.addView(button("Edit report", () -> {
            remember.accept(placement);
            dismiss();
        }), new LinearLayout.LayoutParams(0, -2, 1));
        actions.addView(button("Save PDF", () -> {
            remember.accept(placement);
            dismiss();
            onSave.run();
        }), new LinearLayout.LayoutParams(0, -2, 1));
        root.addView(actions);
        setContentView(root);
        root.requestApplyInsets();
        setOnDismissListener(ignored -> {
            renderer.close();
            if (page != null) page.recycle();
            if (ink != null) ink.recycle();
            file.delete();
        });
        showPage(Math.max(0, Math.min(initialPage, renderer.getPageCount() - 1)));
    }

    int currentPage() { return index; }

    SignaturePlacement currentPlacement() { return placement; }

    float[] viewport() { return new float[]{preview.zoom, preview.panX, preview.panY}; }

    void restoreViewport(int page, float[] viewport) {
        if (page != index || viewport == null) return;
        preview.zoom = viewport[0];
        preview.panX = viewport[1];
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
        Bitmap rendered = null;
        try (PdfRenderer.Page source = renderer.openPage(requested)) {
            int width = source.getWidth(), height = source.getHeight();
            rendered = Bitmap.createBitmap(width * 2, height * 2, Bitmap.Config.ARGB_8888);
            rendered.eraseColor(Color.WHITE);
            source.render(rendered, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY);
            if (page != null) page.recycle();
            page = rendered;
            pageWidth = width;
            pageHeight = height;
            index = requested;
        } catch (RuntimeException error) {
            if (rendered != null) rendered.recycle();
            Toast.makeText(getContext(), "Could not render that page", Toast.LENGTH_LONG).show();
            return;
        }
        pageLabel.setText("Page " + (index + 1) + " of " + renderer.getPageCount());
        previous.setEnabled(index > 0);
        next.setEnabled(index + 1 < renderer.getPageCount());
        updatePlacementControls();
        preview.fitPage();
        preview.invalidate();
    }

    private void placeOnPage() {
        float width = placement == null ? 110 : placement.width;
        placement = new SignaturePlacement(index, (pageWidth - width) / 2f,
                (pageHeight - width * aspect()) / 2f, width).fit(pageWidth, pageHeight, aspect());
        updatePlacementControls();
        preview.invalidate();
    }

    private void updatePlacementControls() {
        boolean here = ink != null && placement != null && placement.page == index;
        place.setEnabled(ink != null && !here);
        if (here) {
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

        PageView(Activity context) {
            super(context);
            setContentDescription("Editable report preview. Tap fields and checkboxes to edit.");
        }

        @Override protected void onDraw(Canvas canvas) {
            if (page == null) return;
            scale = baseScale() * zoom;
            float width = pageWidth * scale, height = pageHeight * scale;
            clampPan(width, height);
            float left = (getWidth() - width) / 2 + panX, top = (getHeight() - height) / 2 + panY;
            paper.set(left, top, left + width, top + height);
            canvas.drawBitmap(page, null, paper, paint);
            paint.setColor(Color.argb(52, 0, 112, 96));
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(0.65f);
            for (PreviewField field : fields) {
                if (field.page != index || field.id.startsWith("c:")) continue;
                RectF bounds = field.bounds;
                canvas.drawRect(left + bounds.left * scale, top + bounds.top * scale,
                        left + bounds.right * scale, top + bounds.bottom * scale, paint);
            }
            paint.setStyle(Paint.Style.FILL);
            signature.setEmpty();
            if (ink == null || placement == null || placement.page != index) return;
            float x = left + placement.x * scale, y = top + placement.y * scale;
            float size = placement.width * scale;
            signature.set(x, y, x + size, y + size * aspect());
            canvas.drawBitmap(ink, null, signature, paint);
            paint.setColor(Color.rgb(0, 112, 96));
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(dp(1));
            canvas.drawRect(signature, paint);
            paint.setStyle(Paint.Style.FILL);
        }

        private float baseScale() {
            if (pageWidth == 0 || pageHeight == 0) return 0;
            return Math.min((float) getWidth() / pageWidth, (float) getHeight() / pageHeight);
        }

        private void clampPan(float width, float height) {
            float rangeX = Math.max(0, (width - getWidth()) / 2);
            float rangeY = Math.max(0, (height - getHeight()) / 2);
            panX = Math.max(-rangeX, Math.min(rangeX, panX));
            panY = Math.max(-rangeY, Math.min(rangeY, panY));
        }

        private void zoomBy(float factor, float focusX, float focusY) {
            float nextZoom = Math.max(1f, Math.min(4f, zoom * factor));
            if (nextZoom < 1.01f) nextZoom = 1f;
            float ratio = nextZoom / zoom;
            panX = (focusX - getWidth() / 2f) * (1 - ratio) + panX * ratio;
            panY = (focusY - getHeight() / 2f) * (1 - ratio) + panY * ratio;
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
                scalingSignature = placement != null && placement.page == index && signature.contains(x, y);
                return true;
            }
            if (pinched) {
                if (action == MotionEvent.ACTION_MOVE && event.getPointerCount() == 2 && pinchSpan > 0) {
                    float nextSpan = span(event);
                    float factor = nextSpan / pinchSpan;
                    pinchSpan = nextSpan;
                    if (scalingSignature) {
                        float width = Math.max(16, Math.min(241, placement.width * factor));
                        float x = placement.x + (placement.width - width) / 2;
                        float y = placement.y + (placement.width - width) * aspect() / 2;
                        placement = new SignaturePlacement(index, x, y, width).fit(pageWidth, pageHeight, aspect());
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
                    if (!paper.contains(event.getX(), event.getY())) return false;
                    downX = event.getX();
                    downY = event.getY();
                    dragging = signature.contains(event.getX(), event.getY());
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
                        if (zoom > 1 && (panning || Math.hypot(dx, dy) >= dp(8))) {
                            panning = true;
                            panX = startPanX + dx;
                            panY = startPanY + dy;
                            clampPan(pageWidth * scale, pageHeight * scale);
                            invalidate();
                        }
                        return true;
                    }
                    placement = new SignaturePlacement(index, (event.getX() - offsetX - paper.left) / scale,
                            (event.getY() - offsetY - paper.top) / scale, placement.width)
                            .fit(pageWidth, pageHeight, aspect());
                    invalidate();
                    return true;
                case MotionEvent.ACTION_UP:
                    if (!dragging && !panning && Math.hypot(event.getX() - downX, event.getY() - downY) < dp(12)) {
                        float x = (event.getX() - paper.left) / scale, y = (event.getY() - paper.top) / scale;
                        for (PreviewField field : fields) {
                            if (field.page == index && field.bounds.contains(x, y)) {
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
