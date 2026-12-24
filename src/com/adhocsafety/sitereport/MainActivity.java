package com.adhocsafety.sitereport;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.ClipData;
import android.content.Intent;
import android.content.res.ColorStateList;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.ImageDecoder;
import android.graphics.Paint;
import android.graphics.Rect;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.provider.MediaStore;
import android.text.Editable;
import android.text.InputType;
import android.text.TextWatcher;
import android.util.AtomicFile;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.WindowInsets;
import android.view.inputmethod.InputMethodManager;
import android.widget.ArrayAdapter;
import android.widget.AutoCompleteTextView;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.HorizontalScrollView;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.Locale;
import java.util.UUID;
import java.util.function.Consumer;
import org.json.JSONArray;
import org.json.JSONObject;

public final class MainActivity extends Activity {
    private static final int INK = Color.rgb(16, 41, 56);
    private static final int TEAL = Color.rgb(0, 112, 96);
    private static final int PAPER = Color.rgb(239, 244, 243);
    private static final int GALLERY = 1, CAMERA = 2, EXPORT_FOLDER = 3;
    private final Handler handler = new Handler();
    private final Runnable persist = this::saveDraft;
    private final ArrayList<String> catalog = new ArrayList<>();
    private final ArrayList<String> brands = new ArrayList<>();
    private JSONObject draft;
    private AtomicFile draftFile;
    private File attachments;
    private LinearLayout root, nav, content;
    private ScrollView scroll;
    private HorizontalScrollView tabScroll;
    private int tab;
    private boolean storageWarning;

    @Override public void onCreate(Bundle state) {
        super.onCreate(state);
        attachments = new File(getFilesDir(), "attachments");
        attachments.mkdirs();
        draftFile = new AtomicFile(new File(getFilesDir(), "draft.json"));
        try {
            draft = new JSONObject(new String(draftFile.readFully(), StandardCharsets.UTF_8));
        } catch (Exception ignored) {
            draft = newDraft();
        }
        loadSuggestions("materials.txt", catalog);
        loadSuggestions("brands.txt", brands);
        tab = state == null ? 0 : state.getInt("tab");

        if (state != null) { exportPdf = state.getBoolean("pdf",true); exportWord = state.getBoolean("word",true); }
        buildShell();
        if (state == null) checkUpdates();
        showTab(tab, 0);
    }

    private void loadSuggestions(String asset, ArrayList<String> suggestions) {
        try (java.io.InputStream input = getAssets().open(asset);
             java.io.BufferedReader reader = new java.io.BufferedReader(
                     new java.io.InputStreamReader(input, StandardCharsets.UTF_8))) {
            String line;
            while ((line = reader.readLine()) != null) if (!line.trim().isEmpty()) suggestions.add(line);
        } catch (IOException error) {
            showError("Could not load suggestions", error);
        }
    }

    private JSONObject newDraft() {
        JSONObject value = new JSONObject();
        ReportData.put(value, "Report date", new SimpleDateFormat("dd/MM/yyyy", Locale.UK).format(new Date()));
        return value;
    }

    @Override protected void onSaveInstanceState(Bundle state) {
        state.putInt("tab", tab); state.putBoolean("pdf",exportPdf); state.putBoolean("word",exportWord);
        super.onSaveInstanceState(state);
    }

    @Override protected void onPause() {
        handler.removeCallbacks(persist);
        saveDraft();
        super.onPause();
    }

    private void changed() {
        handler.removeCallbacks(persist);
        handler.postDelayed(persist, 220);
    }

    private boolean saveDraft() {
        FileOutputStream output = null;
        try {
            output = draftFile.startWrite();
            output.write(draft.toString().getBytes(StandardCharsets.UTF_8));
            draftFile.finishWrite(output);
            storageWarning = false;
            return true;
        } catch (IOException error) {
            if (output != null) draftFile.failWrite(output);
            if (!storageWarning) Toast.makeText(this, "Draft could not be saved on this device", Toast.LENGTH_LONG).show();
            storageWarning = true;
            return false;
        }
    }

    private int dp(float value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }

    private GradientDrawable background(int color, int radius) {
        GradientDrawable shape = new GradientDrawable();
        shape.setColor(color);
        shape.setCornerRadius(dp(radius));
        return shape;
    }

    private LinearLayout column() {
        LinearLayout view = new LinearLayout(this);
        view.setOrientation(LinearLayout.VERTICAL);
        return view;
    }

    private TextView label(String text, int size, int color, boolean bold) {
        TextView view = new TextView(this);
        view.setText(text);
        view.setTextSize(size);
        view.setTextColor(color);
        if (bold) view.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        return view;
    }

    private Button button(String text, boolean primary, Runnable action) {
        Button view = new Button(this);
        view.setText(text);
        view.setAllCaps(false);
        view.setTextColor(primary ? Color.WHITE : TEAL);
        view.setBackgroundTintList(ColorStateList.valueOf(primary ? TEAL : Color.rgb(222, 239, 234)));
        view.setMinHeight(dp(48));
        view.setOnClickListener(v -> action.run());
        return view;
    }

    private void buildShell() {
        root = column();
        root.setBackgroundColor(PAPER);
        root.setOnApplyWindowInsetsListener((view, insets) -> {
            if (android.os.Build.VERSION.SDK_INT >= 30) {
                android.graphics.Insets bars = insets.getInsets(WindowInsets.Type.systemBars() | WindowInsets.Type.displayCutout());
                android.graphics.Insets keyboard = insets.getInsets(WindowInsets.Type.ime());
                view.setPadding(bars.left, bars.top, bars.right, Math.max(bars.bottom, keyboard.bottom));
            }
            return insets;
        });
        if (android.os.Build.VERSION.SDK_INT >= 30) getWindow().setDecorFitsSystemWindows(false);
        getWindow().setStatusBarColor(INK);
        LinearLayout heading = new LinearLayout(this);
        heading.setGravity(Gravity.CENTER_VERTICAL);
        heading.setPadding(dp(16), dp(10), dp(12), dp(10));
        heading.setBackgroundColor(INK);
        TextView title = label("Adhoc Site Reports", 22, Color.WHITE, true);
        heading.addView(title, new LinearLayout.LayoutParams(0, -2, 1));
        heading.addView(button("New", false, this::confirmNew));
        root.addView(heading);

        tabScroll = new HorizontalScrollView(this);
        tabScroll.setHorizontalScrollBarEnabled(false);
        nav = new LinearLayout(this);
        nav.setPadding(dp(8), dp(5), dp(8), dp(5));
        tabScroll.addView(nav);
        root.addView(tabScroll);
        scroll = new ScrollView(this);
        scroll.setFillViewport(true);
        content = column();
        content.setPadding(dp(14), dp(5), dp(14), dp(16));
        scroll.addView(content);
        root.addView(scroll, new LinearLayout.LayoutParams(-1, 0, 1));

        LinearLayout footer = new LinearLayout(this);
        footer.setPadding(dp(10), dp(4), dp(10), dp(4));
        footer.setBackgroundColor(Color.WHITE);
        footer.addView(button("Export report", true, this::choosePdf), new LinearLayout.LayoutParams(-1, -2));
        root.addView(footer);
        setContentView(root);
        root.requestApplyInsets();
    }

    private void showTab(int selected, int position) {
        View focused = getCurrentFocus();
        if (focused != null && (selected != tab || editing.isEmpty())) {
            ((InputMethodManager) getSystemService(INPUT_METHOD_SERVICE)).hideSoftInputFromWindow(focused.getWindowToken(), 0);
            focused.clearFocus();
        }
        if (selected != tab) editing = "";
        tab = selected;
        nav.removeAllViews();
        for (int i = 0; i < ReportData.TABS.length; i++) {
            final int next = i;
            Button item = button(ReportData.TABS[i], i == tab, () -> showTab(next, 0));
            item.setSelected(i == tab);
            nav.addView(item);
            if (i == tab) tabScroll.post(() -> tabScroll.smoothScrollTo(item.getLeft() - dp(8), 0));
        }
        content.removeAllViews();
        scroll.post(() -> scroll.scrollTo(0, position));
        switch (tab) {
            case 0: details(); break;
            case 1: checklist(); break;
            case 2: materials(); break;
            case 3: remarks(); break;
            case 4: photos(); break;
            case 5: signoff(); break;
            default: throw new IllegalStateException("Unknown section");
        }
    }

    private void refresh() { showTab(tab, scroll.getScrollY()); }

    private LinearLayout card(String title) {
        LinearLayout panel = column();
        panel.setBackground(background(Color.WHITE, 14));
        panel.setPadding(dp(14), dp(12), dp(14), dp(12));
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(-1, -2);
        params.setMargins(0, dp(9), 0, dp(3));
        content.addView(panel, params);
        if (!title.isEmpty()) panel.addView(label(title, 18, INK, true));
        return panel;
    }

    private EditText input(LinearLayout parent, String name, String value, int type,
                           boolean multiline, ArrayList<String> suggestions, Consumer<String> update) {
        TextView caption = label(name, 13, INK, true);
        caption.setPadding(0, dp(12), 0, 0);
        parent.addView(caption);
        EditText view;
        if (suggestions != null) {
            view = autocomplete(suggestions);
        } else {
            view = new EditText(this);
        }
        view.setTextColor(INK);
        view.setTextSize(16);
        GradientDrawable surface = background(Color.rgb(247, 250, 249), 8);
        surface.setStroke(dp(1), Color.rgb(190, 207, 204));
        view.setBackground(surface);
        view.setPadding(dp(10), dp(9), dp(10), dp(9));
        view.setOnFocusChangeListener((v, active) ->
                surface.setStroke(dp(active ? 2 : 1), active ? TEAL : Color.rgb(190, 207, 204)));
        view.setInputType(type | (multiline ? InputType.TYPE_TEXT_FLAG_MULTI_LINE : 0));
        view.setSingleLine(!multiline);
        if (multiline) view.setMinLines(2);
        view.setText(value);
        view.setMinHeight(dp(48));
        view.setContentDescription(name);
        parent.addView(view, new LinearLayout.LayoutParams(-1, -2));
        view.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
            @Override public void onTextChanged(CharSequence s, int start, int before, int count) {
                update.accept(s.toString());
                changed();
            }
            @Override public void afterTextChanged(Editable text) {}
        });
        return view;
    }

    private AutoCompleteTextView autocomplete(ArrayList<String> suggestions) {
        AutoCompleteTextView view = new AutoCompleteTextView(this);
        view.setThreshold(1);
        view.setAdapter(new ArrayAdapter<>(this, android.R.layout.simple_dropdown_item_1line, suggestions));
        view.setOnClickListener(ignored -> {
            if (view.length() == 0) view.showDropDown();
        });
        return view;
    }

    private EditText field(LinearLayout parent, String name, int type) {
        return input(parent, name, draft.optString(name), type, false, null,
                value -> ReportData.put(draft, name, value));
    }

    private void details() {
        LinearLayout panel = card("Report details");
        field(panel, ReportData.DETAILS[0], InputType.TYPE_CLASS_DATETIME | InputType.TYPE_DATETIME_VARIATION_DATE);
        for (int i = 1; i < ReportData.DETAILS.length; i++) {
            if (i == 2) panel = card("Client and site");
            field(panel, ReportData.DETAILS[i], InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_WORDS);
        }
    }

    private void checklist() {
        card("").addView(button("PDF tick size", false, this::chooseTickSize));
        JSONObject selected = ReportData.object(draft, "checks");
        for (int group = 0; group < ReportData.CHECKS.length; group++) {
            String[] options = ReportData.CHECKS[group];
            LinearLayout panel = card("");
            final int groupIndex = group;
            TextView count = section(panel, options[0], selectionCount(group, selected));
            if (folded.contains(options[0])) continue;
            for (int index = 1; index < options.length; index++) {
                String key = group + ":" + index;
                CheckBox check = new CheckBox(this);
                check.setText(options[index]);
                check.setTextColor(INK);
                check.setTextSize(16);
                check.setPadding(dp(2), 0, dp(8), 0);
                check.setMinHeight(dp(48));
                check.setChecked(selected.optBoolean(key));
                panel.addView(check);
                LinearLayout details = column();
                panel.addView(details);
                Runnable toggle = () -> {
                    boolean visible = check.isChecked();
                    if (key.equals("5:6") || key.equals("5:7"))
                        visible = selected.optBoolean("5:6") || selected.optBoolean("5:7");
                    details.setVisibility(visible ? View.VISIBLE : View.GONE);
                };
                switch (key) {
                    case "0:5": field(details, "AMC ref. no.", InputType.TYPE_CLASS_TEXT); break;
                    case "2:1": field(details, "Make", InputType.TYPE_CLASS_TEXT); break;
                    case "2:2": field(details, "Loops", InputType.TYPE_CLASS_NUMBER); break;
                    case "2:3": field(details, "No. of zones", InputType.TYPE_CLASS_NUMBER); break;
                    case "5:4": field(details, "Monitoring brand", InputType.TYPE_CLASS_TEXT); break;
                    case "5:5": field(details, "Non-monitoring brand", InputType.TYPE_CLASS_TEXT); break;
                    case "5:7": field(details, "Pump specs", InputType.TYPE_CLASS_TEXT); break;
                }
                details.setPadding(dp(30),0,0,0);
                toggle.run();
                check.setOnCheckedChangeListener((view, value) -> {
                    ReportData.put(selected, key, value);
                    count.setText(selectionCount(groupIndex, selected));
                    if (key.equals("5:6")) refresh();
                    else toggle.run();
                    changed();
                });
            }
        }
        field(card("Other systems"), "Other systems or details", InputType.TYPE_CLASS_TEXT);
    }

    private void chooseTickSize() {
        String[] sizes = {"Standard", "Large", "Extra large"};
        new AlertDialog.Builder(this).setTitle("PDF tick size")
                .setSingleChoiceItems(sizes, ReportPdf.tickSetting(this), (dialog, selection) -> {
                    getSharedPreferences("export", MODE_PRIVATE).edit().putInt("tick-size", selection).apply();
                    dialog.dismiss();
                })
                .setNegativeButton("Cancel", null).show();
    }

    private final java.util.Set<String> folded = new java.util.HashSet<>();
    private String editing = "";
    private int activeIndex = -1;

    private LinearLayout row(LinearLayout parent) {
        LinearLayout line = new LinearLayout(this);
        line.setGravity(Gravity.CENTER_VERTICAL);
        parent.addView(line, new LinearLayout.LayoutParams(-1, -2));
        return line;
    }

    private void share(LinearLayout line, View child, float weight) {
        line.addView(child, new LinearLayout.LayoutParams(0, -2, weight));
    }

    private TextView section(LinearLayout panel, String title, String count) {
        LinearLayout head = row(panel);
        head.setMinimumHeight(dp(48));
        boolean closed = folded.contains(title);
        TextView arrow = label(closed ? "›" : "⌄", 22, TEAL, true);
        head.addView(arrow, dp(24), -2);
        share(head, label(title, 17, INK, true), 1);
        TextView total = label(count, 14, TEAL, true);
        total.setPadding(dp(6), 0, 0, 0);
        head.addView(total);
        head.setFocusable(true);
        head.setOnClickListener(v -> {
            if (closed) folded.remove(title);
            else folded.add(title);
            if (editing.equals(title)) editing = "";
            refresh();
        });
        return total;
    }

    private String selectionCount(int group, JSONObject selected) {
        int count = 0;
        for (int i = 1; i < ReportData.CHECKS[group].length; i++)
            if (selected.optBoolean(group + ":" + i)) count++;
        return count + " selected";
    }

    private void summary(LinearLayout panel, String key, int index, String title, String note, String qty) {
        View divider = new View(this);
        divider.setBackgroundColor(PAPER);
        panel.addView(divider, -1, dp(1));
        LinearLayout line = row(panel);
        line.setMinimumHeight(dp(56));
        line.setPadding(0, dp(10), 0, dp(10));
        line.addView(label((index + 1) + ".  ", 14, TEAL, true));
        LinearLayout text = column();
        share(line, text, 1);
        TextView name = label(title, 16, INK, true);
        name.setMaxLines(2);
        name.setEllipsize(android.text.TextUtils.TruncateAt.END);
        text.addView(name);
        if (!note.isEmpty()) {
            TextView detail = label(note, 14, Color.rgb(77, 99, 108), false);
            detail.setMaxLines(1);
            detail.setEllipsize(android.text.TextUtils.TruncateAt.END);
            text.addView(detail);
        }
        if (qty != null) {
            TextView amount = label(qty.isEmpty() ? "Qty —" : "Qty " + qty, 15, TEAL, true);
            amount.setMaxWidth(dp(105));
            amount.setPadding(dp(8), 0, 0, 0);
            line.addView(amount);
        }
        line.addView(label("  ✎", 18, TEAL, false));
        line.setFocusable(true);
        line.setOnClickListener(v -> editEntry(key, index));
    }

    private void editEntry(String key, int index) {
        editing = key;
        activeIndex = index;
        refresh();
    }

    private void focusEntry(EditText field) {
        field.post(() -> {
            if (!field.isAttachedToWindow()) return;
            field.requestFocus();
            field.setSelection(field.length());
            android.graphics.Rect bounds = new android.graphics.Rect();
            field.getDrawingRect(bounds);
            scroll.offsetDescendantRectToMyCoords(field, bounds);
            scroll.scrollTo(0, bounds.top - dp(72));
            ((InputMethodManager) getSystemService(INPUT_METHOD_SERVICE)).showSoftInput(field, 0);
        });
    }

    private void entryActions(LinearLayout panel, JSONArray entries, int index, String noun) {
        LinearLayout actions = row(panel);
        share(actions, button("Remove " + noun, false, () -> {
            entries.remove(index);
            changed();
            editEntry("", -1);
        }), 1);
        share(actions, button("Done", false, () -> editEntry("", -1)), 1);
    }

    private void materials() {
        for (String name : ReportData.MATERIAL_SECTIONS) {
            JSONArray rows = ReportData.array(draft, name);
            LinearLayout panel = card("");
            section(panel, name, rows.length() + (rows.length() == 1 ? " item" : " items"));
            if (folded.contains(name)) continue;
            for (int index = 0; index < rows.length(); index++) {
                JSONObject item = rows.optJSONObject(index);
                if (item == null) continue;
                String desc = item.optString("description").trim();
                String qty = item.optString("quantity").trim();
                if (!editing.equals(name) || activeIndex != index) {
                    ArrayList<String> notes = new ArrayList<>();
                    for (String key : new String[]{"remark", "Observation", "Reason for damage"}) {
                        String value = item.optString(key).trim();
                        if (!value.isEmpty()) notes.add(value);
                    }
                    summary(panel, name, index, desc.isEmpty() ? "Add description" : desc,
                            String.join(" · ", notes), qty);
                    continue;
                }
                EditText description = input(panel, "Item " + (index + 1) + " description",
                        item.optString("description"), InputType.TYPE_CLASS_TEXT, false, catalog,
                        value -> ReportData.put(item, "description", value));
                LinearLayout fields = row(panel);
                LinearLayout quantity = column(), remark = column();
                share(fields, quantity, 1);
                share(fields, remark, 2);
                remark.setPadding(dp(10), 0, 0, 0);
                input(quantity, "Quantity", qty, InputType.TYPE_CLASS_NUMBER | InputType.TYPE_NUMBER_FLAG_DECIMAL,
                        false, null, value -> ReportData.put(item, "quantity", value));
                input(remark, "Remark", item.optString("remark"), InputType.TYPE_CLASS_TEXT,
                        true, brands, value -> ReportData.put(item, "remark", value)).setMinLines(1);
                if (name.equals("Material replaced")) {
                    for (String key : new String[]{"Observation", "Reason for damage"}) {
                        input(panel, key, item.optString(key), InputType.TYPE_CLASS_TEXT,
                                true, null, value -> ReportData.put(item, key, value));
                    }
                }
                entryActions(panel, rows, index, "item");
                focusEntry(description);
            }
            panel.addView(button("+ Add material", true, () -> {
                rows.put(new JSONObject());
                changed();
                editEntry(name, rows.length() - 1);
            }));
        }
    }

    private void remarks() {
        JSONArray comments = ReportData.array(draft, "comments");
        LinearLayout panel = card("Work to be carried out and remarks");
        for (int index = 0; index < comments.length(); index++) {
            int entry = index;
            String value = comments.optString(index);
            if (editing.equals("comments") && activeIndex == index) {
                focusEntry(input(panel, "Remark " + (entry + 1), value, InputType.TYPE_CLASS_TEXT,
                        true, null, text -> ReportData.put(comments, entry, text)));
                entryActions(panel, comments, entry, "remark");
            } else {
                summary(panel, "comments", index, value.trim().isEmpty() ? "Add remark" : value, "", null);
            }
        }
        panel.addView(button("+ Add remark", true, () -> {
            comments.put("");
            changed();
            editEntry("comments", comments.length() - 1);
        }));
    }

    private void photos() {
        LinearLayout panel = card("Site photos");
        LinearLayout actions = row(panel);
        share(actions, button("Choose photos", true, () -> {
            Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT).setType("image/*");
            intent.addCategory(Intent.CATEGORY_OPENABLE);
            intent.putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true);
            launch(intent, GALLERY);
        }), 1);
        share(actions, button("Take photo", false, this::capturePhoto), 1);
        LinearLayout pair = null;
        JSONArray photos = ReportData.array(draft, "photos");
        for (int index = 0; index < photos.length(); index++) {
            int entry = index;
            String file = photos.optString(index);
            if (index % 2 == 0) pair = row(panel);
            LinearLayout tile = column();
            tile.setPadding(dp(3), dp(10), dp(3), 0);
            share(pair, tile, 1);
            if (index % 2 == 0 && index == photos.length() - 1) share(pair, new View(this), 1);
            ImageView image = preview(file, 150);
            image.setScaleType(ImageView.ScaleType.CENTER_CROP);
            image.setOnClickListener(v -> new AlertDialog.Builder(this)
                    .setView(preview(file, 360)).setPositiveButton("Close", null).show());
            image.setContentDescription("Site photo " + (index + 1));
            tile.addView(image);
            tile.addView(button("Remove " + (index + 1), false, () -> {
                photos.remove(entry);
                if (saveDraft()) new File(attachments, file).delete();
                refresh();
            }));
        }
    }

    private ImageView preview(String name, int height) {
        ImageView view = new ImageView(this);
        view.setLayoutParams(new LinearLayout.LayoutParams(-1, dp(height)));
        view.setScaleType(ImageView.ScaleType.FIT_CENTER);
        BitmapFactory.Options options = new BitmapFactory.Options();
        options.inSampleSize = height > 140 ? 4 : 2;
        view.setImageBitmap(BitmapFactory.decodeFile(new File(attachments, name).getPath(), options));
        return view;
    }

    private void capturePhoto() {
        File pending = new File(getCacheDir(), "capture.jpg");
        if (pending.exists() && !pending.delete()) {
            Toast.makeText(this, "Could not prepare the camera", Toast.LENGTH_LONG).show();
            return;
        }
        Intent intent = new Intent(MediaStore.ACTION_IMAGE_CAPTURE);
        intent.putExtra(MediaStore.EXTRA_OUTPUT, CameraOutput.URI);
        intent.setClipData(ClipData.newRawUri("Site photo", CameraOutput.URI));
        intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_GRANT_WRITE_URI_PERMISSION);
        launch(intent, CAMERA);
    }

    private void launch(Intent intent, int request) {
        try {
            startActivityForResult(intent, request);
        } catch (android.content.ActivityNotFoundException error) {
            Toast.makeText(this, "No app is available for this action", Toast.LENGTH_LONG).show();
        }
    }

    @Override protected void onActivityResult(int request, int result, Intent data) {
        super.onActivityResult(request, result, data);
        if (result != RESULT_OK) return;
        if (request == EXPORT_FOLDER && data != null && data.getData() != null) {
            folderChosen(data.getData());
        } else if (request == GALLERY && data != null) {
            ClipData clips = data.getClipData();
            ArrayList<Uri> selected = new ArrayList<>();
            if (clips != null) {
                for (int i = 0; i < clips.getItemCount(); i++) selected.add(clips.getItemAt(i).getUri());
            } else if (data.getData() != null) {
                selected.add(data.getData());
            }
            importPhotos(selected, false);
        } else if (request == CAMERA) {
            ArrayList<Uri> captured = new ArrayList<>();
            captured.add(CameraOutput.URI);
            importPhotos(captured, true);
        }
    }

    private void importPhotos(ArrayList<Uri> images, boolean camera) {
        if (images.isEmpty()) return;
        AlertDialog busy = progress("Adding photos…");
        new Thread(() -> {
            ArrayList<String> imported = new ArrayList<>();
            int failures = 0;
            for (Uri uri : images) {
                String name = UUID.randomUUID() + ".jpg";
                File target = new File(attachments, name);
                try {
                    Bitmap image = ImageDecoder.decodeBitmap(ImageDecoder.createSource(getContentResolver(), uri),
                            (decoder, info, source) -> {
                                int edge = Math.max(info.getSize().getWidth(), info.getSize().getHeight());
                                if (edge > 2200) {
                                    float scale = 2200f / edge;
                                    decoder.setTargetSize(Math.max(1, Math.round(info.getSize().getWidth() * scale)),
                                            Math.max(1, Math.round(info.getSize().getHeight() * scale)));
                                }
                                decoder.setAllocator(ImageDecoder.ALLOCATOR_SOFTWARE);
                            });
                    try (OutputStream out = new FileOutputStream(target)) {
                        if (!image.compress(Bitmap.CompressFormat.JPEG, 90, out)) throw new IOException("Image encoding failed.");
                    } finally {
                        image.recycle();
                    }
                    imported.add(name);
                } catch (IOException | RuntimeException error) {
                    target.delete();
                    failures++;
                }
            }
            if (camera) new File(getCacheDir(), "capture.jpg").delete();
            int skipped = failures;
            runOnUiThread(() -> {
                busy.dismiss();
                JSONArray photos = ReportData.array(draft, "photos");
                for (String file : imported) photos.put(file);
                saveDraft();
                refresh();
                if (skipped > 0) Toast.makeText(this, skipped + " photo(s) could not be added", Toast.LENGTH_LONG).show();
            });
        }, "Photo import").start();
    }

    private void signoff() {
        android.content.SharedPreferences settings = getSharedPreferences("export", MODE_PRIVATE);
        input(card("Report header"), "Emergency contact", settings.getString("emergency", ""),
                InputType.TYPE_CLASS_PHONE, false, null,
                value -> settings.edit().putString("emergency", value).apply());
        person(card("Technician"), ReportData.TECH_FIELDS);
        person(card("Verifying engineer"), ReportData.ENG_FIELDS);
        LinearLayout panel = card("Client acknowledgement");
        field(panel, ReportData.CLIENT_FIELDS[0], InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_WORDS);
        field(panel, ReportData.CLIENT_FIELDS[1], InputType.TYPE_CLASS_PHONE);
        field(panel, ReportData.CLIENT_FIELDS[2], InputType.TYPE_CLASS_DATETIME | InputType.TYPE_DATETIME_VARIATION_DATE);
        panel = card("Client signature");
        String filename = ReportData.text(draft, "signature");
        if (!filename.isEmpty()) {
            ImageView image = preview(filename, 120);
            image.setContentDescription("Client signature");
            panel.addView(image);
            panel.addView(button("Remove signature", false, () -> {
                draft.remove("signature");
                draft.remove("signature-placement");
                if (saveDraft()) new File(attachments, filename).delete();
                refresh();
            }));
        }
        panel.addView(button(filename.isEmpty() ? "Capture client signature" : "Replace client signature",
                true, this::captureSignature));
    }

    private void remember(String[] fields) {
        String name = ReportData.text(draft, fields[0]);
        String phone = ReportData.text(draft, fields[1]);
        if (!name.isEmpty() && phone.replaceAll("[^0-9]", "").length() >= 7)
            getSharedPreferences(fields[0], MODE_PRIVATE).edit().putString(name, phone).apply();
    }

    private java.util.Map<String,String> contacts(String[] fields) {
        java.util.Map<String,String> result = new java.util.TreeMap<>(String.CASE_INSENSITIVE_ORDER);
        getSharedPreferences(fields[0], MODE_PRIVATE).getAll().forEach((k,v) -> result.put(k,v.toString()));
        return result;
    }

    private void person(LinearLayout panel, String[] fields) {
        java.util.Map<String,String> book = contacts(fields);
        AutoCompleteTextView name = (AutoCompleteTextView) input(panel, fields[0], draft.optString(fields[0]),
                InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_WORDS, false,
                new ArrayList<>(book.keySet()), value -> ReportData.put(draft, fields[0], value));
        EditText phone = field(panel, fields[1], InputType.TYPE_CLASS_PHONE);
        name.setOnItemClickListener((p,v,i,id) -> phone.setText(book.get(name.getText().toString())));
        name.addTextChangedListener(new TextWatcher() {
            private String previous;
            public void beforeTextChanged(CharSequence s,int a,int b,int c) {
                previous = book.get(s.toString().trim());
            }
            public void afterTextChanged(Editable s) {}
            public void onTextChanged(CharSequence s,int a,int b,int c) {
                String match = book.get(s.toString().trim());
                if (match != null) phone.setText(match);
                else if (phone.getText().toString().equals(previous)) phone.setText("");
            }
        });
        String date = fields[2];
        EditText editor = input(panel, date + " (dd/MM/yyyy)", ReportData.text(draft, date),
                InputType.TYPE_CLASS_DATETIME | InputType.TYPE_DATETIME_VARIATION_DATE, false, null,
                value -> ReportData.put(draft, date + " override", value));
        LinearLayout actions = new LinearLayout(this);
        panel.addView(actions);
        share(actions, button("Pick date", false, () -> {
            java.util.Calendar day = java.util.Calendar.getInstance();
            SimpleDateFormat format = new SimpleDateFormat("dd/MM/yyyy", Locale.UK);
            format.setLenient(false);
            try { day.setTime(format.parse(editor.getText().toString())); }
            catch (java.text.ParseException ignored) { }
            new android.app.DatePickerDialog(this, (picker, year, month, number) -> {
                day.set(year, month, number);
                editor.setText(format.format(day.getTime()));
            }, day.get(java.util.Calendar.YEAR), day.get(java.util.Calendar.MONTH),
                    day.get(java.util.Calendar.DAY_OF_MONTH)).show();
        }), 1);
        share(actions, button("Use report date", false, () -> {
            editor.setText(ReportData.text(draft, "Report date"));
            draft.remove(date + " override");
            changed();
        }), 1);
    }

    private void checkUpdates() {
        new Thread(() -> {
            java.net.HttpURLConnection connection = null;
            try {
                connection = (java.net.HttpURLConnection) new java.net.URL(
                    "https://api.github.com/repos/timothyjacobmail/Adhoc-Files/releases/latest").openConnection();
                connection.setConnectTimeout(5000);
                connection.setReadTimeout(5000);
                connection.setRequestProperty("User-Agent", "Adhoc-Site-Reports");
                try (java.util.Scanner in = new java.util.Scanner(connection.getInputStream(), "UTF-8")) {
                    String tag = new JSONObject(in.useDelimiter("\\A").next()).getString("tag_name");
                    if (!tag.matches("v[0-9]+[.][0-9]+")) return;
                    String current = getPackageManager().getPackageInfo(getPackageName(),0).versionName;
                    String[] next = tag.substring(1).split("[.]"), local = current.split("[.]");
                    int major = Integer.compare(Integer.parseInt(next[0]), Integer.parseInt(local[0]));
                    if (major < 0 || (major == 0 && Integer.parseInt(next[1]) <= Integer.parseInt(local[1]))) return;
                    runOnUiThread(() -> {
                        if (isFinishing() || isDestroyed()) return;
                        new AlertDialog.Builder(this).setTitle("Update available")
                            .setMessage("Adhoc Site Reports " + tag + " is available.")
                            .setNegativeButton("Later", null)
                            .setPositiveButton("Update now", (d,w) -> {
                                try {
                                    startActivity(new Intent(Intent.ACTION_VIEW, android.net.Uri.parse(
                                        "https://github.com/timothyjacobmail/Adhoc-Files/releases/tag/" + tag)));
                                } catch (android.content.ActivityNotFoundException ignored) {
                                    android.widget.Toast.makeText(this,"No browser installed",1).show();
                                }
                            }).show();
                    });
                }
            } catch (Exception offline) {
                // Reports remain usable without GitHub access.
            } finally {
                if (connection != null) connection.disconnect();
            }
        }).start();
    }

    private void captureSignature() {
        SignaturePad pad = new SignaturePad();
        LinearLayout panel = column();
        panel.setPadding(dp(16), dp(8), dp(16), dp(8));
        panel.addView(pad, new LinearLayout.LayoutParams(-1, dp(190)));
        AlertDialog dialog = new AlertDialog.Builder(this).setTitle("Client signature")
                .setView(panel).setNegativeButton("Cancel", null)
                .setNeutralButton("Clear", null).setPositiveButton("Use signature", null).create();
        dialog.setOnShowListener(ignored -> {
            dialog.getButton(AlertDialog.BUTTON_NEUTRAL).setOnClickListener(v -> pad.clear());
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> {
                if (!pad.hasInk) {
                    Toast.makeText(this, "Ask the client to sign in the box", Toast.LENGTH_SHORT).show();
                    return;
                }
                String previous = ReportData.text(draft, "signature");
                String name = UUID.randomUUID() + ".png";
                File file = new File(attachments, name);
                try (OutputStream output = new FileOutputStream(file)) {
                    if (!pad.image.compress(Bitmap.CompressFormat.PNG, 100, output)) throw new IOException("Signature encoding failed.");
                } catch (IOException error) {
                    file.delete();
                    showError("Signature could not be saved", error);
                    return;
                }
                ReportData.put(draft, "signature", name);
                if (ReportData.text(draft, ReportData.CLIENT_FIELDS[2]).isEmpty()) {
                    ReportData.put(draft, ReportData.CLIENT_FIELDS[2],
                            new SimpleDateFormat("dd/MM/yyyy", Locale.UK).format(new Date()));
                }
                if (saveDraft() && !previous.isEmpty()) new File(attachments, previous).delete();
                dialog.dismiss();
                refresh();
            });
        });
        dialog.show();
    }

    private final class SignaturePad extends View {
        private final Bitmap image = Bitmap.createBitmap(960, 420, Bitmap.Config.ARGB_8888);
        private final Canvas surface = new Canvas(image);
        private final Paint stroke = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint render = new Paint(Paint.FILTER_BITMAP_FLAG);
        private boolean hasInk;
        private float x, y;

        SignaturePad() {
            super(MainActivity.this);
            setContentDescription("Draw the client signature here");
            stroke.setColor(INK);
            stroke.setStrokeWidth(5);
            stroke.setStrokeCap(Paint.Cap.ROUND);
            clear();
        }

        void clear() {
            image.eraseColor(Color.WHITE);
            hasInk = false;
            invalidate();
        }

        @Override protected void onDraw(Canvas canvas) {
            canvas.drawBitmap(image, null, new Rect(0, 0, getWidth(), getHeight()), render);
        }

        @Override public boolean onTouchEvent(MotionEvent event) {
            float nextX = event.getX() * image.getWidth() / getWidth();
            float nextY = event.getY() * image.getHeight() / getHeight();
            if (event.getActionMasked() == MotionEvent.ACTION_DOWN) {
                getParent().requestDisallowInterceptTouchEvent(true);
                surface.drawPoint(nextX, nextY, stroke);
            } else if (event.getActionMasked() == MotionEvent.ACTION_MOVE || event.getActionMasked() == MotionEvent.ACTION_UP) {
                surface.drawLine(x, y, nextX, nextY, stroke);
            } else {
                return true;
            }
            x = nextX;
            y = nextY;
            hasInk = true;
            invalidate();
            if (event.getActionMasked() == MotionEvent.ACTION_UP) performClick();
            return true;
        }

        @Override public boolean performClick() { return super.performClick(); }
    }

    private AlertDialog progress(String title) {
        return new AlertDialog.Builder(this).setMessage(title).setCancelable(false).show();
    }

    private void choosePdf() {
        openPreview(0, null);
    }

    private void openPreview(int initialPage, float[] viewport) {
        remember(ReportData.TECH_FIELDS);
        remember(ReportData.ENG_FIELDS);
        if (!saveDraft()) return;
        String report = draft.toString();
        AlertDialog busy = progress("Preparing report preview…");
        new Thread(() -> {
            File file = null;
            Bitmap ink = null;
            try {
                JSONObject snapshot = new JSONObject(report);
                file = File.createTempFile("preview-", ".pdf", getCacheDir());
                SignaturePlacement fallback;
                ArrayList<PreviewField> fields = new ArrayList<>();
                try (OutputStream output = new FileOutputStream(file)) {
                    fallback = ReportPdf.write(this, snapshot, attachments, output, true, fields);
                }
                String filename = ReportData.text(snapshot, "signature");
                if (!filename.isEmpty()) ink = SignaturePlacement.ink(new File(attachments, filename));
                File rendered = file;
                Bitmap previewInk = ink;
                runOnUiThread(() -> {
                    busy.dismiss();
                    if (isFinishing() || isDestroyed()) {
                        if (previewInk != null) previewInk.recycle();
                        rendered.delete();
                        return;
                    }
                    try {
                        PdfPreview preview = new PdfPreview(this, rendered, previewInk, SignaturePlacement.read(snapshot),
                                fallback, this::savePlacement, this::exportOptions,
                                fields, initialPage, this::editPreviewField);
                        preview.show();
                        preview.restoreViewport(initialPage, viewport);
                    } catch (IOException | RuntimeException error) {
                        if (previewInk != null) previewInk.recycle();
                        rendered.delete();
                        showError("PDF preview could not be opened", error);
                    }
                });
            } catch (Exception error) {
                if (ink != null) ink.recycle();
                if (file != null) file.delete();
                runOnUiThread(() -> {
                    busy.dismiss();
                    showError("PDF preview could not be created", error);
                });
            }
        }, "PDF preview").start();
    }

    private void refreshPreview(PdfPreview preview) {
        int page = preview.currentPage();
        float[] viewport = preview.viewport();
        savePlacement(preview.currentPlacement());
        preview.dismiss();
        openPreview(page, viewport);
    }

    private void editPreviewField(String id, PdfPreview preview) {
        if (id.equals("add")) {
            String[] choices = {"Work remark", "Material existing", "Material required", "Material replaced"};
            new AlertDialog.Builder(this).setTitle("Add row").setItems(choices, (dialog, item) -> {
                if (item == 0) {
                    JSONArray entries = ReportData.array(draft, "comments");
                    editPreviewField("r:" + entries.length(), preview);
                } else {
                    editPreviewField("m:" + choices[item] + ":-1:description", preview);
                }
            }).setNegativeButton("Cancel", null).show();
            return;
        }
        if (id.startsWith("c:")) {
            String key = id.substring(2);
            JSONObject checks = ReportData.object(draft, "checks");
            ReportData.put(checks, key, !checks.optBoolean(key));
            refreshPreview(preview);
            return;
        }

        if (id.startsWith("r:")) {
            int index = Integer.parseInt(id.substring(2));
            JSONArray entries = ReportData.array(draft, "comments");
            editPreviewText(preview, "Work remark", entries.optString(index), true, false, false, null, value -> {
                while (entries.length() < index) entries.put("");
                ReportData.put(entries, index, value);
            }, index < entries.length() ? () -> entries.remove(index) : null);
            return;
        }
        if (id.startsWith("m:")) {
            String[] target = id.split(":");
            JSONArray rows = ReportData.array(draft, target[1]);
            int index = Integer.parseInt(target[2]);
            String property = target[3];
            JSONObject row = index < 0 ? null : rows.optJSONObject(index);
            String current = row == null ? "" : row.optString(property);
            editPreviewText(preview, target[1] + " — " + property, current, !property.equals("quantity") && !property.equals("description"),
                    property.equals("quantity"), false,
                    property.equals("description") ? catalog : property.equals("remark") ? brands : null, value -> {
                        if (row != null) ReportData.put(row, property, value);
                        else if (!value.isEmpty()) {
                            JSONObject created = new JSONObject();
                            ReportData.put(created, property, value);
                            // Keep a tapped blank slot on its original side of the PDF.
                            while (rows.length() < index) rows.put(new JSONObject());
                            rows.put(created);
                        }
                    }, row != null ? () -> rows.remove(index) : null);
            return;
        }
        String target = id.substring(2);
        if (target.equals("Technician date") || target.equals("Engineer date")) {
            editPreviewText(preview, target + " (clear to use report date)", ReportData.text(draft, target),
                    false, false, false, null, value -> {
                        if (value.isEmpty()) draft.remove(target + " override");
                        else if (!value.equals(ReportData.text(draft, target)))
                            ReportData.put(draft, target + " override", value);
                    }, null);
            return;
        }
        String key = target;
        String[] fields = key.equals("Technician name") ? ReportData.TECH_FIELDS
                : key.equals("Engineer name") ? ReportData.ENG_FIELDS : null;
        java.util.Map<String,String> book = fields == null ? null : contacts(fields);
        editPreviewText(preview, key, draft.optString(key), false, false, key.endsWith("mobile"),
                book == null ? null : new ArrayList<>(book.keySet()), value -> {
                    if (book != null && !value.equals(draft.optString(key))) {
                        String previous = book.get(ReportData.text(draft, key));
                        String number = book.get(value.trim());
                        if (number != null || ReportData.text(draft, fields[1]).equals(previous))
                            ReportData.put(draft, fields[1], number == null ? "" : number);
                    }
                    ReportData.put(draft, key, value);
                }, null);
    }

    private void editPreviewText(PdfPreview preview, String label, String current, boolean multiline,
                                 boolean numeric, boolean phone, ArrayList<String> suggestions,
                                 Consumer<String> apply, Runnable remove) {
        LinearLayout panel = column();
        panel.setPadding(dp(20), dp(4), dp(20), dp(4));
        EditText field;
        if (suggestions == null) {
            field = new EditText(this);
        } else {
            field = autocomplete(suggestions);
        }
        int type = phone ? InputType.TYPE_CLASS_PHONE : numeric
                ? InputType.TYPE_CLASS_NUMBER | InputType.TYPE_NUMBER_FLAG_DECIMAL
                : InputType.TYPE_CLASS_TEXT;
        field.setInputType(type | (multiline ? InputType.TYPE_TEXT_FLAG_MULTI_LINE : 0));
        field.setSingleLine(!multiline);
        if (multiline) field.setMinLines(3);
        field.setText(current);
        field.setSelection(field.length());
        panel.addView(field);
        AlertDialog.Builder builder = new AlertDialog.Builder(this).setTitle(label).setView(panel)
                .setNegativeButton("Cancel", null)
                .setPositiveButton("Apply", (dialog, button) -> {
                    apply.accept(field.getText().toString().trim());
                    remember(ReportData.TECH_FIELDS);
                    remember(ReportData.ENG_FIELDS);
                    refreshPreview(preview);
                });
        if (remove != null) builder.setNeutralButton("Remove row", (dialog, button) -> {
            remove.run();
            refreshPreview(preview);
        });
        AlertDialog dialog = builder.create();
        field.requestFocus();
        dialog.getWindow().setSoftInputMode(android.view.WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_VISIBLE);
        dialog.show();
    }

    private void savePlacement(SignaturePlacement placement) {
        if (placement == null) draft.remove("signature-placement");
        else ReportData.put(draft, "signature-placement", placement.json());
        saveDraft();
    }

    private boolean exportPdf = true, exportWord = true;

    private void exportOptions() {
        LinearLayout panel = column();
        panel.setPadding(dp(20),dp(10),dp(20),dp(8));
        CheckBox pdf = new CheckBox(this), word = new CheckBox(this);
        pdf.setText("PDF document");
        word.setText("Word document (.docx)");
        for (CheckBox box : new CheckBox[]{pdf,word}) {
            box.setMinHeight(dp(48));
            box.setChecked(true);
            panel.addView(box);
        }
        String saved = getSharedPreferences("export", MODE_PRIVATE).getString("tree","");
        Uri tree = saved.isEmpty() ? null : Uri.parse(saved);
        if (tree != null) {
            panel.addView(label("Folder  " + tree.getLastPathSegment(),14,INK,false));
        }
        AlertDialog dialog = new AlertDialog.Builder(this).setTitle("Export report").setView(panel)
                .setNegativeButton("Cancel",null).setPositiveButton("Save both files",null).create();
        if (tree != null) dialog.setButton(AlertDialog.BUTTON_NEUTRAL,"Change folder",
                (d,w) -> pickFolder(pdf.isChecked(),word.isChecked()));
        dialog.show();
        Button save = dialog.getButton(AlertDialog.BUTTON_POSITIVE);
        for (CheckBox box : new CheckBox[]{pdf,word}) box.setOnCheckedChangeListener((v,on) -> {
            boolean any = pdf.isChecked() || word.isChecked();
            save.setEnabled(any);
            dialog.getButton(AlertDialog.BUTTON_NEUTRAL).setEnabled(any);
            save.setText(pdf.isChecked() && word.isChecked() ? "Save both files" :
                    pdf.isChecked() ? "Save PDF" : word.isChecked() ? "Save Word" : "Save");
        });
        save.setOnClickListener(v -> {
            dialog.dismiss();
            if (tree == null) pickFolder(pdf.isChecked(),word.isChecked());
            else exportFiles(tree,pdf.isChecked(),word.isChecked());
        });
    }

    private void pickFolder(boolean pdf, boolean word) {
        exportPdf = pdf;
        exportWord = word;
        launch(new Intent(Intent.ACTION_OPEN_DOCUMENT_TREE).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION |
                Intent.FLAG_GRANT_WRITE_URI_PERMISSION | Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION), EXPORT_FOLDER);
    }

    private void folderChosen(Uri tree) {
        try {
            int flags = Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_GRANT_WRITE_URI_PERMISSION;
            getContentResolver().takePersistableUriPermission(tree,flags);
            android.content.SharedPreferences settings = getSharedPreferences("export", MODE_PRIVATE);
            String previous = settings.getString("tree","");
            settings.edit().putString("tree",tree.toString()).apply();
            if (!previous.isEmpty() && !previous.equals(tree.toString())) {
                try { getContentResolver().releasePersistableUriPermission(Uri.parse(previous),flags); }
                catch (SecurityException ignored) {}
            }
            exportFiles(tree,exportPdf,exportWord);
        } catch (SecurityException error) { showError("Choose a writable folder",error); }
    }

    private void exportFiles(Uri tree, boolean pdf, boolean word) {
        String report = draft.toString();
        AlertDialog busy = progress("Saving report…");
        new Thread(() -> {
            ReportExport result = new ReportExport();
            try {
                result.save(this,tree,new JSONObject(report),attachments,pdf,word);
                runOnUiThread(() -> {
                    busy.dismiss();
                    if (!isFinishing() && !isDestroyed()) exportComplete(result);
                });
            } catch (Exception error) {
                runOnUiThread(() -> {
                    busy.dismiss();
                    if (!isFinishing() && !isDestroyed()) showError("Could not save report. Check the export folder",error);
                });
            }
        },"Report export").start();
    }

    private void exportComplete(ReportExport result) {
        LinearLayout panel = column();
        panel.setPadding(dp(20),dp(12),dp(20),0);
        panel.addView(label(result.base,16,INK,true));
        for (int i=0; i<result.files.size(); i++) {
            Uri uri = result.files.get(i);
            String type = result.types.get(i);
            String format = ReportExport.PDF.equals(type) ? "PDF" : "Word";
            LinearLayout line = row(panel);
            share(line,button("Open "+format,false,() -> {
                try {
                    startActivity(new Intent(Intent.ACTION_VIEW).setDataAndType(uri,type)
                            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION));
                } catch (android.content.ActivityNotFoundException e) {
                    Toast.makeText(this,"No "+format+" viewer installed",Toast.LENGTH_LONG).show();
                }
            }),1);
            share(line,button("Share "+format,false,() -> shareFiles(new ArrayList<>(java.util.Collections.singletonList(uri)),type)),1);
        }
        if (result.files.size()==2) panel.addView(button("Share both",true,() -> shareFiles(result.files,"*/*")));
        new AlertDialog.Builder(this).setTitle("Report saved").setView(panel).setPositiveButton("Done",null).show();
    }

    private void shareFiles(ArrayList<Uri> files, String type) {
        Intent send = new Intent(files.size()==1 ? Intent.ACTION_SEND : Intent.ACTION_SEND_MULTIPLE).setType(type);
        if (files.size()==1) send.putExtra(Intent.EXTRA_STREAM,files.get(0));
        else send.putParcelableArrayListExtra(Intent.EXTRA_STREAM,files);
        ClipData clip = ClipData.newRawUri("Site report",files.get(0));
        for (int i=1; i<files.size(); i++) clip.addItem(new ClipData.Item(files.get(i)));
        send.setClipData(clip);
        send.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
        startActivity(Intent.createChooser(send,"Share site report"));
    }

    private void confirmNew() {
        new AlertDialog.Builder(this).setTitle("Start a new report?")
                .setMessage("This clears the current draft. Export it first if you need a copy.")
                .setNegativeButton("Cancel", null).setPositiveButton("New report", (dialog, which) -> {
                    JSONObject previous = draft;
                    remember(ReportData.TECH_FIELDS);
                    remember(ReportData.ENG_FIELDS);
                    draft = newDraft();
                    folded.clear();
                    editing = "";
                    if (saveDraft()) {
                        File[] files = attachments.listFiles();
                        if (files != null) for (File file : files) file.delete();
                    } else {
                        draft = previous;
                    }
                    showTab(0, 0);
                }).show();
    }

    private void showError(String title, Exception error) {
        new AlertDialog.Builder(this).setTitle(title).setMessage(error.getMessage()).setPositiveButton("OK", null).show();
    }
}


