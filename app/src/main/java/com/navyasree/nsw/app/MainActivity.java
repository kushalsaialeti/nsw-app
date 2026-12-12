package com.navyasree.nsw.app;

import android.content.Intent;
import android.content.SharedPreferences;
import android.graphics.Bitmap;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;
import android.view.View;
import android.widget.ArrayAdapter;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.Spinner;
import android.widget.TextView;
import android.widget.Toast;

import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.PickVisualMediaRequest;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.appcompat.app.AlertDialog;
import androidx.appcompat.app.AppCompatActivity;

import com.google.android.material.button.MaterialButton;
import com.google.android.material.button.MaterialButtonToggleGroup;
import com.google.android.material.card.MaterialCardView;
import com.google.android.material.materialswitch.MaterialSwitch;
import com.google.android.material.progressindicator.LinearProgressIndicator;
import com.google.android.material.slider.Slider;
import com.google.android.material.textfield.TextInputEditText;
import com.navyasree.nsw.R;
import com.navyasree.nsw.engine.Pattern;
import com.navyasree.nsw.engine.Settings;
import com.navyasree.nsw.engine.Stats;

import java.io.File;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public class MainActivity extends AppCompatActivity {

    private static final String[] MACHINES = {"Tajima (DST)", "Melco (EXP)", "Barudan / ZSK (DST)",
            "Brother / Baby Lock (PES)", "Janome (DST)", "Other DST machine"};

    private final ExecutorService worker = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "nsw-engine");
        t.setPriority(Thread.NORM_PRIORITY + 1);
        return t;
    });
    private final Handler ui = new Handler(Looper.getMainLooper());

    private ImageView image;
    private TextView imageHint, viewLabel, status, stats, widthLabel, colorsLabel;
    private TextInputEditText name;
    private Slider width, colors;
    private MaterialButtonToggleGroup density;
    private MaterialSwitch removeBg, stitchBg, crop;
    private Spinner machine;
    private MaterialButton convert, pick, batch;
    private LinearProgressIndicator progress;
    private MaterialCardView results;
    private LinearLayout swatches;

    private Bitmap photo;
    private Converter.Output last;
    private boolean showingEmbroidery;
    private boolean busy;
    private List<Uri> pendingBatch;
    private List<Converter.Output> batchOutputs;

    private ActivityResultLauncher<PickVisualMediaRequest> pickOne;
    private ActivityResultLauncher<PickVisualMediaRequest> pickMany;
    private ActivityResultLauncher<Uri> pickFolder;
    private Runnable afterFolderPicked;

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        setContentView(R.layout.activity_main);
        image = findViewById(R.id.image);
        imageHint = findViewById(R.id.imageHint);
        viewLabel = findViewById(R.id.viewLabel);
        status = findViewById(R.id.status);
        stats = findViewById(R.id.stats);
        widthLabel = findViewById(R.id.widthLabel);
        colorsLabel = findViewById(R.id.colorsLabel);
        name = findViewById(R.id.name);
        width = findViewById(R.id.width);
        colors = findViewById(R.id.colors);
        density = findViewById(R.id.density);
        removeBg = findViewById(R.id.removeBg);
        stitchBg = findViewById(R.id.stitchBg);
        crop = findViewById(R.id.crop);
        machine = findViewById(R.id.machine);
        convert = findViewById(R.id.convert);
        pick = findViewById(R.id.pick);
        batch = findViewById(R.id.batch);
        progress = findViewById(R.id.progress);
        results = findViewById(R.id.results);
        swatches = findViewById(R.id.swatches);

        machine.setAdapter(new ArrayAdapter<>(this, android.R.layout.simple_spinner_dropdown_item, MACHINES));
        restorePrefs();
        width.addOnChangeListener((s, v, u) -> updateLabels());
        colors.addOnChangeListener((s, v, u) -> updateLabels());
        removeBg.setOnCheckedChangeListener((v, c) -> { stitchBg.setEnabled(c); crop.setEnabled(c); });
        updateLabels();

        pickOne = registerForActivityResult(new ActivityResultContracts.PickVisualMedia(), uri -> {
            if (uri != null) loadPhoto(uri);
        });
        pickMany = registerForActivityResult(new ActivityResultContracts.PickMultipleVisualMedia(30), uris -> {
            if (uris != null && !uris.isEmpty()) startBatch(new ArrayList<>(uris));
        });
        pickFolder = registerForActivityResult(new ActivityResultContracts.OpenDocumentTree(), uri -> {
            if (uri == null) return;
            try {
                getContentResolver().takePersistableUriPermission(uri,
                        Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_GRANT_WRITE_URI_PERMISSION);
            } catch (SecurityException ignored) { }
            prefs().edit().putString("folder", uri.toString()).apply();
            if (afterFolderPicked != null) { Runnable r = afterFolderPicked; afterFolderPicked = null; r.run(); }
        });

        PickVisualMediaRequest imagesOnly = new PickVisualMediaRequest.Builder()
                .setMediaType(ActivityResultContracts.PickVisualMedia.ImageOnly.INSTANCE).build();
        pick.setOnClickListener(v -> pickOne.launch(imagesOnly));
        batch.setOnClickListener(v -> new AlertDialog.Builder(this)
                .setTitle("Batch convert")
                .setMessage("Pick up to 30 photos. Each one is converted with the settings on this screen "
                        + "and saved as its own folder (DST, EXP, PES, PDF and preview) in a folder you choose.")
                .setPositiveButton("Pick photos", (d, w) -> pickMany.launch(imagesOnly))
                .setNegativeButton("Cancel", null).show());
        convert.setOnClickListener(v -> convertCurrent());
        image.setOnClickListener(v -> toggleView());
        findViewById(R.id.saveFolder).setOnClickListener(v -> saveLast());
        findViewById(R.id.shareDst).setOnClickListener(v -> { if (last != null) Files.share(this, java.util.Collections.singletonList(last.dst), "Share DST"); });
        findViewById(R.id.sharePdf).setOnClickListener(v -> { if (last != null) Files.share(this, java.util.Collections.singletonList(last.pdf), "Share PDF"); });
        findViewById(R.id.shareAll).setOnClickListener(v -> { if (last != null) Files.share(this, last.all(), "Share design files"); });

        // make sure the app's own storage folder exists (also used by the CI phone test)
        getExternalFilesDir(null);
        handleShareIntent(getIntent());
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        handleShareIntent(intent);
    }

    @SuppressWarnings("deprecation")
    private void handleShareIntent(Intent i) {
        if (i == null || !Intent.ACTION_SEND.equals(i.getAction())) return;
        String testFile = i.getStringExtra("nsw_test_file");   // CI smoke test: file in app storage
        if (testFile != null) {
            autoConvert = i.getBooleanExtra("nsw_autoconvert", false);
            loadPhoto(Uri.fromFile(new File(getExternalFilesDir(null), testFile)));
            return;
        }
        Uri uri = Build.VERSION.SDK_INT >= 33 ? i.getParcelableExtra(Intent.EXTRA_STREAM, Uri.class)
                : (Uri) i.getParcelableExtra(Intent.EXTRA_STREAM);
        autoConvert = i.getBooleanExtra("nsw_autoconvert", false);
        if (uri != null) loadPhoto(uri);
    }

    /** Set by the CI smoke test: convert as soon as the shared photo has loaded. */
    private boolean autoConvert;

    @Override
    protected void onDestroy() {
        super.onDestroy();
        worker.shutdownNow();
    }

    // ---------------------------------------------------------------- settings

    private SharedPreferences prefs() { return getSharedPreferences("nsw", MODE_PRIVATE); }

    private void restorePrefs() {
        SharedPreferences p = prefs();
        width.setValue(clampStep(p.getFloat("width", 400), 60, 500, 10));
        colors.setValue(clampStep(p.getFloat("colors", 19), 4, 30, 1));
        removeBg.setChecked(p.getBoolean("removeBg", true));
        stitchBg.setChecked(p.getBoolean("stitchBg", true));
        crop.setChecked(p.getBoolean("crop", true));
        int d = p.getInt("density", 1);
        density.check(d == 0 ? R.id.densLight : d == 2 ? R.id.densRich : R.id.densNormal);
        machine.setSelection(Math.min(MACHINES.length - 1, p.getInt("machine", 0)));
    }

    private static float clampStep(float v, float lo, float hi, float step) {
        v = Math.max(lo, Math.min(hi, v));
        return lo + Math.round((v - lo) / step) * step;
    }

    private void savePrefs() {
        int d = density.getCheckedButtonId() == R.id.densLight ? 0 : density.getCheckedButtonId() == R.id.densRich ? 2 : 1;
        prefs().edit().putFloat("width", width.getValue()).putFloat("colors", colors.getValue())
                .putBoolean("removeBg", removeBg.isChecked()).putBoolean("stitchBg", stitchBg.isChecked())
                .putBoolean("crop", crop.isChecked()).putInt("density", d)
                .putInt("machine", machine.getSelectedItemPosition()).apply();
    }

    private void updateLabels() {
        float mm = width.getValue();
        widthLabel.setText(String.format(Locale.ENGLISH, "Width: %.0f mm (%.1f in)", mm, mm / 25.4));
        colorsLabel.setText(String.format(Locale.ENGLISH, "Thread colours: %d", (int) colors.getValue()));
    }

    private Settings settingsFromUi() {
        Settings s = new Settings();
        s.widthMm = width.getValue();
        s.colors = (int) colors.getValue();
        s.removeBackground = removeBg.isChecked();
        s.stitchBackground = stitchBg.isChecked();
        s.cropToSubject = crop.isChecked();
        int id = density.getCheckedButtonId();
        if (id == R.id.densLight) { s.rowSpacingMm = 0.34; s.topRowSpacingMm = 0.34; }
        else if (id == R.id.densRich) { s.rowSpacingMm = 0.24; s.topRowSpacingMm = 0.24; }
        // keep big designs fast on the phone: never more than ~2000 grid cells across
        s.cellMm = Math.max(0.25, s.widthMm / 2000.0);
        return s;
    }

    private String machineName() { return MACHINES[machine.getSelectedItemPosition()]; }

    // ---------------------------------------------------------------- single photo

    private void loadPhoto(Uri uri) {
        if (busy) return;
        setBusy(true, "Opening photo…");
        worker.execute(() -> {
            try {
                Bitmap bm = PhotoLoader.load(this, uri);
                String nm = PhotoLoader.displayName(this, uri);
                ui.post(() -> {
                    photo = bm;
                    last = null;
                    results.setVisibility(View.GONE);
                    name.setText(nm);
                    showPhoto();
                    convert.setEnabled(true);
                    setBusy(false, String.format(Locale.ENGLISH, "Photo %d × %d px. Choose settings and tap Convert.",
                            bm.getWidth(), bm.getHeight()));
                    Log.i("NSW", "photo loaded " + bm.getWidth() + "x" + bm.getHeight());
                    if (autoConvert) { autoConvert = false; convertCurrent(); }
                });
            } catch (Throwable e) {
                Log.e("NSW", "open failed", e);
                ui.post(() -> setBusy(false, "Couldn't open that picture: " + e.getMessage()));
            }
        });
    }

    private void convertCurrent() {
        if (photo == null || busy) return;
        savePrefs();
        Settings s = settingsFromUi();
        String nm = Files.safeName(name.getText() == null ? "design" : name.getText().toString());
        String mc = machineName();
        Bitmap src = photo;
        setBusy(true, "Starting…");
        worker.execute(() -> {
            try {
                Converter.Output o = Converter.run(this, src, nm, s, mc, (step, pct) -> ui.post(() -> {
                    progress.setProgressCompat(pct, true);
                    status.setText(step);
                }));
                ui.post(() -> showResult(o));
            } catch (OutOfMemoryError e) {
                Log.e("NSW", "out of memory", e);
                ui.post(() -> setBusy(false, "Not enough memory for this size. Try a smaller width or close other apps."));
            } catch (Throwable e) {
                Log.e("NSW", "conversion failed", e);
                ui.post(() -> setBusy(false, "Conversion failed: " + e));
            }
        });
    }

    private void showResult(Converter.Output o) {
        last = o;
        setBusy(false, String.format(Locale.ENGLISH, "Done in %.1f s.%s", o.millis / 1000.0,
                o.note != null ? " " + o.note : ""));
        Stats st = o.stats;
        stats.setText(String.format(Locale.ENGLISH,
                "Size      %.0f × %.0f mm (%.2f × %.2f in)%n"
                        + "Stitches  %,d%n"
                        + "Colours   %d   (changes %d)%n"
                        + "Trims     %,d%n"
                        + "Thread    %,.0f m top · %,.0f m bobbin%n"
                        + "Files     %s .dst .exp .pes + PDF + PNG",
                st.widthMm(), st.heightMm(), st.widthMm() / 25.4, st.heightMm() / 25.4,
                st.stitches, st.colors, st.colorChanges, st.trims, st.threadM(), st.bobbinM(), o.name));
        swatches.removeAllViews();
        for (Pattern.Thread t : o.pattern.threads) {
            View v = new View(this);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 1f);
            lp.setMarginEnd(2);
            v.setLayoutParams(lp);
            v.setBackgroundColor(0xFF000000 | t.rgb);
            swatches.addView(v);
        }
        results.setVisibility(View.VISIBLE);
        showEmbroidery();
        Log.i("NSW", String.format(Locale.ENGLISH, "RESULT ok name=%s stitches=%d colours=%d trims=%d size=%.0fx%.0fmm "
                        + "time=%dms mask=%b dst=%dB pdf=%dB png=%dB note=%s", o.name, st.stitches, st.colors, st.trims,
                st.widthMm(), st.heightMm(), o.millis, o.maskUsed, o.dst.length(), o.pdf.length(), o.png.length(), o.note));
    }

    private void saveLast() {
        if (last == null) return;
        withFolder(() -> {
            Uri tree = Uri.parse(prefs().getString("folder", ""));
            Converter.Output o = last;
            worker.execute(() -> {
                try {
                    Files.saveToTree(this, tree, o.name, o.all());
                    ui.post(() -> Toast.makeText(this, "Saved to folder \"" + o.name + "\"", Toast.LENGTH_LONG).show());
                } catch (Throwable e) {
                    prefs().edit().remove("folder").apply();
                    ui.post(() -> Toast.makeText(this, "Couldn't save there (" + e.getMessage() + "). Pick the folder again.",
                            Toast.LENGTH_LONG).show());
                }
            });
        });
    }

    /** Runs r once a writable output folder is known, asking the user to pick one if needed. */
    private void withFolder(Runnable r) {
        String f = prefs().getString("folder", null);
        if (f != null) { r.run(); return; }
        new AlertDialog.Builder(this)
                .setTitle("Choose where to save")
                .setMessage("Pick a folder (for example Download or a USB stick). NSW will remember it.")
                .setPositiveButton("Choose folder", (d, w) -> { afterFolderPicked = r; pickFolder.launch(null); })
                .setNegativeButton("Cancel", null).show();
    }

    // ---------------------------------------------------------------- batch

    private void startBatch(List<Uri> uris) {
        if (busy) return;
        pendingBatch = uris;
        withFolder(this::runBatch);
    }

    private void runBatch() {
        List<Uri> uris = pendingBatch;
        if (uris == null) return;
        pendingBatch = null;
        savePrefs();
        Settings s = settingsFromUi();
        String mc = machineName();
        Uri tree = Uri.parse(prefs().getString("folder", ""));
        batchOutputs = new ArrayList<>();
        setBusy(true, "Batch: " + uris.size() + " photos");
        worker.execute(() -> {
            int ok = 0;
            StringBuilder errors = new StringBuilder();
            for (int k = 0; k < uris.size(); k++) {
                final int idx = k;
                try {
                    Bitmap bm = PhotoLoader.load(this, uris.get(k));
                    String nm = PhotoLoader.displayName(this, uris.get(k));
                    Converter.Output o = Converter.run(this, bm, nm, s, mc, (step, pct) -> ui.post(() -> {
                        progress.setProgressCompat((idx * 100 + pct) / uris.size(), true);
                        status.setText(String.format(Locale.ENGLISH, "Photo %d of %d: %s", idx + 1, uris.size(), step));
                    }));
                    Files.saveToTree(this, tree, o.name, o.all());
                    batchOutputs.add(o);
                    ok++;
                    final Converter.Output shown = o;
                    ui.post(() -> { last = shown; showResult(shown); setBusy(true, "Saved " + shown.name); });
                    bm.recycle();
                } catch (Throwable e) {
                    errors.append("\n• photo ").append(k + 1).append(": ").append(e.getMessage());
                }
            }
            final int done = ok;
            ui.post(() -> {
                setBusy(false, String.format(Locale.ENGLISH, "Batch finished: %d of %d saved to your folder.", done, uris.size()));
                if (errors.length() > 0)
                    new AlertDialog.Builder(this).setTitle("Some photos failed").setMessage(errors.toString().trim())
                            .setPositiveButton("OK", null).show();
            });
        });
    }

    // ---------------------------------------------------------------- view helpers

    private void toggleView() {
        if (last == null || photo == null) return;
        if (showingEmbroidery) showPhoto(); else showEmbroidery();
    }

    private void showPhoto() {
        image.setImageBitmap(photo);
        imageHint.setVisibility(View.GONE);
        showingEmbroidery = false;
        viewLabel.setText(last != null ? "Photo · tap for embroidery" : "Photo");
        viewLabel.setVisibility(View.VISIBLE);
    }

    private void showEmbroidery() {
        if (last == null) return;
        image.setImageBitmap(last.preview);
        imageHint.setVisibility(View.GONE);
        showingEmbroidery = true;
        viewLabel.setText("Embroidery preview · tap for photo");
        viewLabel.setVisibility(View.VISIBLE);
    }

    private void setBusy(boolean b, String msg) {
        busy = b;
        progress.setVisibility(b ? View.VISIBLE : View.GONE);
        if (b) progress.setProgressCompat(0, false);
        convert.setEnabled(!b && photo != null);
        pick.setEnabled(!b);
        batch.setEnabled(!b);
        status.setText(msg);
    }

    @SuppressWarnings("unused")
    private static String size(File f) {
        return String.format(Locale.ENGLISH, "%.1f MB", f.length() / 1048576.0);
    }
}
