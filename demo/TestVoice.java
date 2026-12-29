package ir.zabanfly.voice.v2;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.app.Dialog;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.media.AudioFormat;
import android.media.AudioRecord;
import android.media.MediaRecorder;
import android.net.Uri;
import android.os.Bundle;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.View;
import android.widget.*;
import ir.zabanfly.voice.OfflineVoice;
import ir.zabanfly.voice.VoiceModels;
import ir.zabanfly.voice.VoiceModels.Pack;
import java.io.*;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Locale;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.FutureTask;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public final class TestVoice extends Activity {
    private static final int INK = 0xff132947, BLUE = 0xff2455ca, MUTED = 0xff4a637e, LIGHT = 0xffecf2ff;
    private static final int PICK = 34, MIC = 35;
    private final ExecutorService worker = Executors.newSingleThreadExecutor();
    private OfflineVoice engine; // accessed on worker only
    private LinearLayout panel;
    private TextView status, transcript;
    private Button record, choose, browse, abort;
    private TextView current;
    private ProgressBar bar;
    private SharedPreferences prefs;
    private VoiceModels store;
    private Pack active;
    private volatile boolean aborting, dead;
    private boolean transferring;
    private Spinner languages;
    private final ArrayList<String> modes = new ArrayList<>();
    private volatile boolean stop, cancel;
    private boolean ready, recording, busy;
    private int dp(int v) {
        return Math.round(v * getResources().getDisplayMetrics().density);
    }
    private GradientDrawable fill(int color) {
        GradientDrawable g = new GradientDrawable();
        g.setColor(color);
        g.setCornerRadius(dp(16));
        return g;
    }
    private void add(View v, int height, int top) {
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(-1, height);
        p.topMargin = dp(top);
        panel.addView(v, p);
    }
    private TextView label(String text, int size, int color, int margin, boolean bold) {
        TextView v = new TextView(this);
        v.setText(text);
        v.setTextSize(size);
        v.setTextColor(color);
        v.setGravity(Gravity.RIGHT | Gravity.CENTER_VERTICAL);
        v.setTextDirection(View.TEXT_DIRECTION_RTL);
        if (bold)
            v.setTypeface(Typeface.DEFAULT_BOLD);
        add(v, -2, margin);
        return v;
    }
    private Button button(String name, int bg, int fg) {
        Button b = new Button(this);
        b.setText(name);
        b.setTextColor(fg);
        b.setTextSize(16);
        b.setAllCaps(false);
        b.setBackground(fill(bg));
        b.setElevation(0);
        add(b, dp(55), 14);
        return b;
    }
    @Override
    protected void onCreate(Bundle saved) {
        super.onCreate(saved);
        ScrollView page = new ScrollView(this);
        page.setBackgroundColor(0xfff7f9ff);
        page.setOnApplyWindowInsetsListener((v, insets) -> {
            v.setPadding(insets.getSystemWindowInsetLeft(), insets.getSystemWindowInsetTop(),
                insets.getSystemWindowInsetRight(), insets.getSystemWindowInsetBottom());
            return insets;
        });
        store = new VoiceModels(new File(getNoBackupFilesDir(), "speech"));
        prefs = getSharedPreferences("voice", MODE_PRIVATE);
        panel = new LinearLayout(this);
        panel.setOrientation(LinearLayout.VERTICAL);
        panel.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        panel.setPadding(dp(22), dp(26), dp(22), dp(30));
        page.addView(panel);
        setContentView(page);
        TextView brand = label("ZABAN FLY   /   VOICE 2.0", 13, BLUE, 0, true);
        brand.setGravity(Gravity.LEFT);
        brand.setTextDirection(View.TEXT_DIRECTION_LTR);
        label("تبدیل زندهٔ صدا به متن", 26, INK, 14, true);
        label("صدا فقط روی گوشی پردازش می‌شود و ذخیره نمی‌شود.",
            14, MUTED, 6, false);
        browse = button("دانلود و مدیریت مدل‌ها", BLUE, 0xffffffff);
        browse.setOnClickListener(v -> catalog());
        choose = button("انتخاب فایل مدل از گوشی", LIGHT, BLUE);
        current = label("هنوز مدلی انتخاب نشده", 15, INK, 18, true);
        languages = new Spinner(this, Spinner.MODE_DIALOG);
        languages.setPrompt("زبان گفتار");
        languages.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        add(languages, dp(52), 4);
        bar = new ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal);
        bar.setMax(100);
        add(bar, dp(10), 12);
        abort = button("لغو دانلود", LIGHT, BLUE);
        abort.setOnClickListener(v -> {
            aborting = true;
            abort.setEnabled(false);
            status.setText("در حال لغو…");
        });
        status = label("یک مدل دانلود کن یا فایل فشردهٔ قبلی رو از گوشی انتخاب کن.", 15, INK, 10, false);
        status.setMinHeight(dp(46));
        record = button("شروع ضبط", BLUE, 0xffffffff);
        label("متن تشخیص‌داده‌شده", 14, MUTED, 20, true);
        transcript = label("", 20, INK, 9, false);
        transcript.setMinHeight(dp(100));
        transcript.setBackground(fill(0xffffffff));
        transcript.setTextIsSelectable(true);
        transcript.setPadding(dp(14), dp(14), dp(14), dp(14));
        transcript.setTextAlignment(View.TEXT_ALIGNMENT_TEXT_START);
        transcript.setTextDirection(View.TEXT_DIRECTION_FIRST_STRONG);
        Button copy = button("کپی متن", LIGHT, BLUE);
        copy.setOnClickListener(v -> {
            if (transcript.length() == 0) return;
            ClipboardManager clipboard = (ClipboardManager)getSystemService(CLIPBOARD_SERVICE);
            clipboard.setPrimaryClip(ClipData.newPlainText("ZabanFly", transcript.getText().toString()));
            if (!busy) status.setText("متن کپی شد.");
        });
        choose.setOnClickListener(v -> {
            Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT)
                           .setType("*/*")
                           .addCategory(Intent.CATEGORY_OPENABLE);
            try {
                startActivityForResult(i, PICK);
            } catch (android.content.ActivityNotFoundException e) {
                status.setText("برنامه‌ای برای انتخاب فایل پیدا نشد.");
            }
        });
        record.setOnClickListener(v -> {
            if (recording) {
                stop = true;
                record.setEnabled(false);
                return;
            }
            if (checkSelfPermission(Manifest.permission.RECORD_AUDIO)
                != PackageManager.PERMISSION_GRANTED) {
                requestPermissions(new String[] {Manifest.permission.RECORD_AUDIO}, MIC);
                return;
            }
            startClip();
        });
        controls();
        Pack last = VoiceModels.find(prefs.getString("pack", null));
        if (last != null && store.installed(last))
            load(last, null, false);
    }
    @Override
    public void onRequestPermissionsResult(int request, String[] p, int[] result) {
        super.onRequestPermissionsResult(request, p, result);
        if (request == MIC)
            status.setText(result.length > 0 && result[0] == PackageManager.PERMISSION_GRANTED
                    ? "میکروفون آماده است. برای ضبط دوباره بزن."
                    : "برای ضبط به دسترسی میکروفون نیاز است.");
    }
    @Override
    protected void onActivityResult(int request, int code, Intent data) {
        super.onActivityResult(request, code, data);
        if (request == PICK && code == RESULT_OK && data != null && data.getData() != null)
            load(null, data.getData(), false);
    }
    private static String name(String code) {
        switch (code) {
            case "fa":
                return "فارسی";
            case "en":
                return "انگلیسی";
            case "de":
                return "آلمانی";
            case "fr":
                return "فرانسوی";
            case "tr":
                return "ترکی";
            case "az":
                return "آذربایجانی";
            case "ku-Kurmanji":
                return "کردی کرمانجی";
            case "ku-Sorani":
                return "کردی سورانی";
            case "sr_latn":
                return "صربی لاتین";
            case "no-Bokmål":
                return "نروژی بوکمول";
            case "no-Nynorsk":
                return "نروژی نینورسک";
            case "hi-Deva":
                return "هندی دِواناگری";
            case "mr-Deva":
                return "مراتی دِواناگری";
            case "zh-Hans":
                return "چینی ساده";
            case "zh-Hant":
                return "چینی سنتی";
            case "ja-Hira":
                return "ژاپنی هیراگانا";
            case "ja-Kana":
                return "ژاپنی کانا";
            case "ar-Levantine":
                return "عربی شامی";
            case "ar-Gulf":
                return "عربی خلیج فارس";
            case "uz-Latn":
                return "ازبکی لاتین";
            case "uz-Latin-Russian":
                return "ازبکی لاتین و روسی";
            case "uz-Cyrl":
                return "ازبکی سیریلیک";
            case "yue":
                return "کانتونی";
            default:
                return Locale.forLanguageTag(code).getDisplayName(new Locale("fa"));
        }
    }
    private static String title(Pack p) {
        if (p.id.equals("ar"))
            return "عربی و گویش‌های محلی";
        StringBuilder text = new StringBuilder();
        for (String code : p.languages) {
            if (text.length() > 0)
                text.append("، ");
            text.append(name(code));
        }
        return text.toString();
    }
    private String size(Pack p) {
        return String.format(Locale.US, "%.1f MB", p.bytes / 1048576.0);
    }
    private void controls() {
        browse.setEnabled(!busy);
        choose.setEnabled(!busy);
        browse.setAlpha(busy ? .55f : 1f);
        choose.setAlpha(busy ? .55f : 1f);
        languages.setVisibility(ready ? View.VISIBLE : View.GONE);
        languages.setEnabled(!busy);
        bar.setVisibility(transferring ? View.VISIBLE : View.GONE);
        abort.setVisibility(transferring ? View.VISIBLE : View.GONE);
        record.setEnabled((ready && !busy) || recording);
        record.setAlpha(record.isEnabled() ? 1f : .45f);
        record.setText(recording ? "پایان ضبط" : "شروع ضبط");
        record.setBackground(fill(recording ? 0xffb03548 : BLUE));
    }
    private TextView item(String text, int size, int color) {
        TextView t = new TextView(this);
        t.setText(text);
        t.setTextColor(color);
        t.setTextSize(size);
        t.setTextDirection(View.TEXT_DIRECTION_RTL);
        t.setGravity(Gravity.RIGHT | Gravity.CENTER_VERTICAL);
        return t;
    }
    private void catalog() {
        Dialog dialog = new Dialog(this, android.R.style.Theme_Material_Light_NoActionBar);
        LinearLayout holder = new LinearLayout(this);
        holder.setOrientation(LinearLayout.VERTICAL);
        holder.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        holder.setBackgroundColor(0xfff5f8ff);
        holder.setOnApplyWindowInsetsListener((v, insets) -> {
            v.setPadding(dp(16) + insets.getSystemWindowInsetLeft(),
                dp(12) + insets.getSystemWindowInsetTop(), dp(16) + insets.getSystemWindowInsetRight(),
                dp(8) + insets.getSystemWindowInsetBottom());
            return insets;
        });
        LinearLayout header = new LinearLayout(this);
        TextView heading = item("مدل‌های گفتار", 22, INK);
        heading.setTypeface(Typeface.DEFAULT_BOLD);
        header.addView(heading, new LinearLayout.LayoutParams(0, dp(54), 1));
        Button done = new Button(this);
        done.setText("بازگشت");
        done.setBackground(fill(LIGHT));
        done.setTextColor(BLUE);
        done.setOnClickListener(v -> dialog.dismiss());
        header.addView(done, dp(92), dp(48));
        holder.addView(header);
        TextView helper =
            item("فقط بستهٔ دلخواهت رو دانلود کن. بعد از دانلود، تبدیل صدا به متن آفلاینه.", 14, MUTED);
        helper.setPadding(0, dp(4), 0, dp(10));
        holder.addView(helper);
        EditText search = new EditText(this);
        search.setHint("جست‌وجوی زبان یا نام فایل");
        search.setTextColor(INK);
        search.setHintTextColor(MUTED);
        search.setSingleLine(true);
        search.setTextSize(16);
        search.setBackground(fill(0xffffffff));
        search.setPadding(dp(14), 0, dp(14), 0);
        search.setGravity(Gravity.RIGHT | Gravity.CENTER_VERTICAL);
        holder.addView(search, -1, dp(50));
        TextView count = item("", 13, MUTED);
        holder.addView(count, -1, dp(38));
        ListView list = new ListView(this);
        list.setDivider(null);
        list.setDividerHeight(dp(9));
        holder.addView(list, new LinearLayout.LayoutParams(-1, 0, 1));
        ArrayList<Pack> visible = new ArrayList<>();
        ArrayList<Pack> sorted = new ArrayList<>(VoiceModels.ALL);
        Collections.sort(sorted,
            (a, b)
                -> Integer.compare(a == active ? 0
                        : store.installed(a)   ? 1
                                               : 2,
                    b == active              ? 0
                        : store.installed(b) ? 1
                                             : 2));
        BaseAdapter adapter = new BaseAdapter() {
            public int getCount() {
                return visible.size();
            }
            public Pack getItem(int i) {
                return visible.get(i);
            }
            public long getItemId(int i) {
                return i;
            }
            public View getView(int i, View unused, android.view.ViewGroup parent) {
                Pack p = getItem(i);
                boolean downloaded = store.installed(p);
                LinearLayout row = new LinearLayout(TestVoice.this);
                row.setOrientation(LinearLayout.VERTICAL);
                row.setBackground(fill(p == active ? 0xffe6efff : 0xffffffff));
                row.setPadding(dp(15), dp(13), dp(15), dp(13));
                TextView label = item(title(p), 16, INK);
                label.setTypeface(Typeface.DEFAULT_BOLD);
                row.addView(label);
                TextView file = item(p.fileName + "   ·   " + size(p), 13, MUTED);
                file.setTextDirection(View.TEXT_DIRECTION_LTR);
                file.setGravity(Gravity.LEFT);
                file.setPadding(0, dp(6), 0, dp(7));
                row.addView(file);
                TextView state = item(downloaded
                        ? (p == active ? "مدل فعال  ·  مدیریت" : "دانلودشده  ·  انتخاب یا حذف")
                        : "دانلود",
                    14, downloaded ? 0xff13705f : BLUE);
                state.setTypeface(Typeface.DEFAULT_BOLD);
                row.addView(state);
                return row;
            }
        };
        list.setAdapter(adapter);
        Runnable filter = () -> {
            String query = search.getText().toString().trim().toLowerCase(Locale.ROOT);
            visible.clear();
            for (Pack p : sorted) {
                StringBuilder terms = new StringBuilder(title(p)).append(' ').append(p.fileName);
                for (String code : p.languages) {
                    Locale locale = Locale.forLanguageTag(code);
                    terms.append(" ")
                        .append(code)
                        .append(" ")
                        .append(name(code))
                        .append(" ")
                        .append(locale.getDisplayName(Locale.ENGLISH))
                        .append(" ")
                        .append(locale.getDisplayName(locale));
                }
                if (terms.toString().toLowerCase(Locale.ROOT).contains(query))
                    visible.add(p);
            }
            count.setText(visible.isEmpty() ? "بسته‌ای پیدا نشد"
                                            : String.format(new Locale("fa"), "%d بسته", visible.size()));
            adapter.notifyDataSetChanged();
        };
        search.addTextChangedListener(new TextWatcher() {
            public void beforeTextChanged(CharSequence s, int start, int before, int after) {}
            public void onTextChanged(CharSequence s, int start, int before, int after) {
                filter.run();
            }
            public void afterTextChanged(Editable s) {}
        });
        list.setOnItemClickListener((parent, v, i, id) -> {
            Pack p = visible.get(i);
            if (!store.installed(p)) {
                dialog.dismiss();
                load(p, null, true);
                return;
            }
            new AlertDialog.Builder(this)
                .setTitle(title(p))
                .setMessage(p.fileName + "   ·   " + size(p))
                .setPositiveButton("انتخاب",
                    (d, b) -> {
                        dialog.dismiss();
                        load(p, null, false);
                    })
                .setNegativeButton("حذف از گوشی",
                    (d, b)
                        -> new AlertDialog.Builder(this)
                            .setMessage("نسخهٔ داخل برنامه حذف بشه؟ برای استفادهٔ دوباره باید مدل رو "
                                        + "دانلود یا انتخاب کنی.")
                            .setNegativeButton("انصراف", null)
                            .setPositiveButton("حذف",
                                (dlg, btn) -> {
                                    dialog.dismiss();
                                    remove(p);
                                })
                            .show())
                .setNeutralButton("بازگشت", null)
                .show();
        });
        filter.run();
        dialog.setContentView(holder);
        dialog.getWindow().setSoftInputMode(
            android.view.WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_HIDDEN
            | android.view.WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);
        dialog.show();
    }
    private void remove(Pack p) {
        if (busy)
            return;
        busy = true;
        controls();
        boolean unload = active == p;
        worker.execute(() -> {
            try {
                store.remove(p);
                if (unload && engine != null) {
                    engine.close();
                    engine = null;
                }
                runOnUiThread(() -> {
                    if (unload) {
                        ready = false;
                        active = null;
                        prefs.edit().remove("pack").apply();
                        current.setText("مدلی انتخاب نشده");
                        transcript.setText("");
                    }
                    busy = false;
                    controls();
                    status.setText("بسته از حافظهٔ برنامه حذف شد.");
                });
            } catch (IOException e) {
                runOnUiThread(() -> {
                    busy = false;
                    controls();
                    status.setText("حذف مدل انجام نشد.");
                });
            }
        });
    }
    private void loaded(Pack p) {
        if (dead)
            return;
        ready = true;
        active = p;
        busy = false;
        transferring = false;
        current.setText("زبان گفتار  ·  \u200e" + p.id);
        modes.clear();
        if (p.languages.size() > 1) modes.add(OfflineVoice.AUTO);
        modes.addAll(p.languages);
        int selected = modes.indexOf(prefs.getString("lang." + p.id, modes.get(0)));
        ArrayList<String> labels = new ArrayList<>();
        if (modes.size() > p.languages.size()) labels.add("تشخیص خودکار زبان");
        for (String code : p.languages) labels.add(name(code) + "   ·   \u200e" + code);
        languages.setOnItemSelectedListener(null);
        languages.setAdapter(
            new ArrayAdapter<String>(this, android.R.layout.simple_spinner_dropdown_item, labels));
        languages.setSelection(Math.max(0, selected));
        languages.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener() {
            public void onNothingSelected(AdapterView<?> v) {}
            public void onItemSelected(AdapterView<?> v, View child, int i, long id) {
                if (active == p && i >= 0 && i < modes.size())
                    prefs.edit().putString("lang." + p.id, modes.get(i)).apply();
            }
        });
        prefs.edit().putString("pack", p.id).apply();
        transcript.setText("");
        controls();
        status.setText("آمادهٔ ضبط هستی. برای جمله‌های کوتاه، زبان را انتخاب کن.");
    }
    private void load(Pack pack, Uri uri, boolean download) {
        if (busy || dead)
            return;
        busy = true;
        transferring = download;
        aborting = false;
        abort.setEnabled(true);
        bar.setProgress(0);
        controls();
        status.setText(download ? "در حال اتصال برای دانلود…" : "در حال بررسی مدل…");
        worker.execute(() -> {
            try {
                Pack picked = pack;
                if (download) {
                    final int[] last = {-1};
                    store.download(pack, (n, total) -> {
                        if (aborting || dead)
                            return false;
                        int percent = (int) (n * 100 / total);
                        if (last[0] != percent) {
                            last[0] = percent;
                            runOnUiThread(() -> {
                                if (!aborting && !dead) {
                                    bar.setProgress(percent);
                                    status.setText(String.format(
                                        new Locale("fa"), "دانلود %s  ·  %d٪", pack.id, percent));
                                }
                            });
                        }
                        return true;
                    });
                } else if (uri != null) {
                    try (InputStream input = getContentResolver().openInputStream(uri)) {
                        if (input == null)
                            throw new IOException();
                        picked = store.install(input, (n, total) -> !dead);
                    }
                }
                if (dead)
                    return;
                final Pack use = picked;
                runOnUiThread(() -> {
                    transferring = false;
                    controls();
                    status.setText("در حال آماده‌سازی مدل…");
                });
                OfflineVoice next = new OfflineVoice(store.file(use));
                if (engine != null)
                    engine.close();
                engine = next;
                runOnUiThread(() -> loaded(use));
            } catch (Exception e) {
                runOnUiThread(() -> {
                    if (dead)
                        return;
                    busy = false;
                    transferring = false;
                    controls();
                    status.setText(aborting ? "دانلود لغو شد."
                            : download ? "دانلود کامل نشد. اینترنت و فضای گوشی رو بررسی کن یا مدل رو از "
                                         + "گوشی انتخاب کن."
                            : uri != null ? "فایل شناخته نشد. فایل اصلی با پسوند ‎.tzf.gz رو بدون "
                                            + "استخراج انتخاب کن."
                                          : "مدل باز نشد. از بخش مدیریت، حذفش کن و دوباره دانلود کن.");
                });
            }
        });
    }
    private void startClip() {
        if (busy || !ready || languages.getSelectedItemPosition() < 0) return;
        final String language = modes.get(languages.getSelectedItemPosition());
        stop = cancel = false;
        recording = busy = true;
        controls();
        transcript.setText("");
        status.setText("در حال ضبط…");
        worker.execute(() -> {
            String result = "", message;
            try {
                OfflineVoice.Result r = capture(language);
                if (cancel || r == null) {
                    message = "ضبط لغو شد.";
                } else {
                    result = r.text;
                    message = r.text.isEmpty() ? "گفتاری تشخیص داده نشد. دوباره امتحان کن."
                            : "پایان ضبط  ·  " + name(r.language) + "  ·  " + r.words.size() + " واژه";
                }
            } catch (Exception e) {
                message = "ضبط یا پردازش انجام نشد. میکروفون و فضای آزاد را بررسی کن.";
            }
            final String output = result, state = message;
            runOnUiThread(() -> {
                if (dead) return;
                recording = busy = false;
                controls();
                transcript.setText(output);
                status.setText(state);
            });
        });
    }

    // AudioRecord has its own thread so a long full-context decode cannot block the mic.
    private OfflineVoice.Result capture(String language) throws Exception {
        ArrayBlockingQueue<short[]> queue = new ArrayBlockingQueue<>(200);
        FutureTask<Void> producer = new FutureTask<>(() -> {
            readMic(queue);
            return null;
        });
        try (OfflineVoice.Stream stream = engine.startStream(language)) {
            Thread mic = new Thread(producer, "ZabanFly-mic");
            mic.start();
            try {
                String previous = "";
                int samples = 0, seconds = -1;
                while (!cancel && (!producer.isDone() || !queue.isEmpty())) {
                    short[] block = queue.poll(150, TimeUnit.MILLISECONDS);
                    if (block == null) continue;
                    OfflineVoice.Result r = stream.push(block);
                    samples += block.length;
                    int elapsed = samples / OfflineVoice.SAMPLE_RATE;
                    if (elapsed != seconds || !previous.equals(r.text)) {
                        previous = r.text;
                        seconds = elapsed;
                        String mode = r.language.isEmpty() ? "تشخیص زبان…" : name(r.language);
                        String time = String.format(new Locale("fa"), "%d:%02d", elapsed/60, elapsed%60);
                        runOnUiThread(() -> {
                            if (dead || cancel) return;
                            transcript.setText(r.text);
                            status.setText(stop ? "در حال تکمیل متن…" : "ضبط  ·  " + time + "  ·  " + mode);
                        });
                    }
                }
                producer.get();
                if (cancel) return null;
                runOnUiThread(() -> {
                    if (dead) return;
                    recording = false;
                    controls();
                    status.setText("در حال تکمیل متن…");
                });
                return stream.finish();
            } finally {
                stop = true;
                mic.join();
            }
        }
    }

    private void readMic(ArrayBlockingQueue<short[]> queue) throws IOException {
        android.os.Process.setThreadPriority(android.os.Process.THREAD_PRIORITY_AUDIO);
        int mono = AudioFormat.CHANNEL_IN_MONO, type = AudioFormat.ENCODING_PCM_16BIT;
        int bytes = AudioRecord.getMinBufferSize(16000, mono, type);
        if (bytes <= 0) throw new IOException("Audio input unavailable");
        AudioRecord source = new AudioRecord(MediaRecorder.AudioSource.MIC, 16000, mono, type,
                                             Math.max(bytes, 16384));
        try {
            if (source.getState() != AudioRecord.STATE_INITIALIZED) throw new IOException("No mic");
            if (stop) return;
            source.startRecording();
            if (source.getRecordingState() != AudioRecord.RECORDSTATE_RECORDING)
                throw new IOException("Microphone unavailable");
            while (!stop) {
                short[] chunk = new short[2560];
                int n = source.read(chunk, 0, chunk.length);
                if (n < 1) throw new IOException("Microphone read failed");
                if (!queue.offer(n == chunk.length ? chunk : Arrays.copyOf(chunk, n)))
                    throw new IOException("Decoder cannot keep up with microphone");
            }
        } finally {
            try {
                if (source.getRecordingState() == AudioRecord.RECORDSTATE_RECORDING) source.stop();
            } finally {
                source.release();
            }
        }
    }
    @Override
    protected void onPause() {
        if (recording) {
            cancel = true;
            stop = true;
        }
        super.onPause();
    }
    @Override
    protected void onDestroy() {
        cancel = true;
        stop = true;
        dead = true;
        aborting = true;
        worker.execute(() -> {
            if (engine != null)
                engine.close();
        });
        worker.shutdown();
        super.onDestroy();
    }
}
