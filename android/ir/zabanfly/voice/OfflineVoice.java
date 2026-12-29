package ir.zabanfly.voice;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.zip.GZIPInputStream;
import org.json.*;

/**
 * Synchronous, local TinyASR recognition. Keep one instance per open pack.
 * Run all recognition work on a worker thread. Audio is mono signed 16-bit PCM at 16 kHz.
 */
public final class OfflineVoice implements Closeable {
    static { System.loadLibrary("zfvoice"); }
    public static final int SAMPLE_RATE = 16000;
    public static final String AUTO = "auto";
    public final VoiceModels.Pack pack;
    private final int beam;
    private long handle;
    private boolean lidLoaded;
    private Stream active;

    public OfflineVoice(File model) throws IOException {
        this(model, Math.min(4, Runtime.getRuntime().availableProcessors()), 4);
    }

    /** threads 1..4, beam 1..4. Beam 1 is faster, 4 is the full-context default. */
    public OfflineVoice(File model, int threads, int beam) throws IOException {
        if (threads < 1 || threads > 4 || beam < 1 || beam > 4)
            throw new IllegalArgumentException("Threads and beam must be 1..4");
        this.beam = beam;
        pack = VoiceModels.identify(Objects.requireNonNull(model, "model"));
        handle = openNative(model.getAbsolutePath().getBytes(StandardCharsets.UTF_8),
                resource("silero_vad.onnx", 2204103), resource("tinypar.tpar", 809036), threads);
        if (handle == 0) throw new IOException("Failed to open model");
    }

    private static byte[] resource(String name, int size) throws IOException {
        String path = "/ir/zabanfly/voice/data/" + name + ".gz";
        try (InputStream raw = OfflineVoice.class.getResourceAsStream(path)) {
            if (raw == null) throw new IOException("Missing AAR resource " + path);
            try (DataInputStream in = new DataInputStream(new GZIPInputStream(raw))) {
                byte[] bytes = new byte[size];
                in.readFully(bytes);
                if (in.read() != -1) throw new IOException("Invalid resource size");
                return bytes;
            }
        }
    }

    private void checkIdle() {
        if (handle == 0) throw new IllegalStateException("Voice engine closed");
        if (active != null) throw new IllegalStateException("Finish or close the current stream first");
    }

    private String detect(short[] pcm, int count) {
        if (count == 0) return "";
        if (!lidLoaded) {
            try {
                lidLoaded = loadLidNative(handle, resource("tinylid.bin", 4443098), resource("silero_vad.onnx", 2204103));
            } catch (IOException ex) {
                throw new IllegalStateException("Unable to read language detector", ex);
            }
        }
        return detectNative(handle, pcm, count);
    }

    /** Best match within this pack, or empty on no speech. Examines up to one minute. */
    public synchronized String detectLanguage(short[] pcm) {
        checkIdle();
        return detect(pcm, Math.min(pcm.length, SAMPLE_RATE * 60));
    }

    /** Preserves 1.x default: first language in the pack. Pass AUTO explicitly for detection. */
    public String transcribe(short[] pcm) {
        return transcribe(pcm, pack.languages.get(0));
    }

    public String transcribe(short[] pcm, String language) {
        return transcribeDetailed(pcm, language).text;
    }

    public synchronized Result transcribeDetailed(short[] pcm, String language) {
        checkIdle();
        if (pcm.length < 3200) throw new IllegalArgumentException("At least 0.2 seconds required");
        try (Stream stream = startFile(language)) {
            stream.accept(pcm, 0, pcm.length);
            return stream.finish();
        }
    }

    /** Live mode reports tentative text during speech. */
    public synchronized Stream startStream(String language) {
        return begin(language, true);
    }

    /** Feed a long recording in chunks, with full-context decoding and no provisional text. */
    public synchronized Stream startFile(String language) {
        return begin(language, false);
    }

    private Stream begin(String language, boolean live) {
        checkIdle();
        if (!AUTO.equals(language) && !pack.languages.contains(language))
            throw new IllegalArgumentException("Expected auto or one of " + pack.languages);
        active = new Stream(language, live);
        return active;
    }

    public static final class Word {
        public final String text;
        public final double startSeconds, endSeconds;
        public final boolean join;
        private Word(JSONObject w, double offset) throws JSONException {
            text = w.getString("text");
            startSeconds = offset + w.getDouble("start");
            endSeconds = offset + w.getDouble("end");
            join = w.optBoolean("join", false);
        }
    }

    /** Immutable snapshot. Final paragraph formatting can revise previously committed text. */
    public static final class Result {
        public final String text, language, committedText, partialText;
        public final List<Word> words, partialWords;
        public final boolean finished;
        /** Last end-of-turn event, in seconds and probability; both -1 if unavailable. */
        public final double pauseSeconds, endOfTurnProbability;

        private Result(Stream s, boolean finished) {
            this.finished = finished;
            language = s.language;
            words = Collections.unmodifiableList(new ArrayList<>(s.committed));
            partialWords = Collections.unmodifiableList(new ArrayList<>(s.partial));
            committedText = render(words, new StringBuilder()).toString();
            partialText = render(partialWords, new StringBuilder()).toString();
            text = render(partialWords, new StringBuilder(committedText)).toString();
            pauseSeconds = s.pause;
            endOfTurnProbability = s.probability;
        }

        private static StringBuilder render(List<Word> words, StringBuilder b) {
            for (Word word : words) {
                if (!word.join && b.length() > 0 && b.charAt(b.length() - 1) != '\n') b.append(' ');
                b.append(word.text);
            }
            return b;
        }
    }

    public final class Stream implements Closeable {
        private final boolean live;
        private final List<Word> committed = new ArrayList<>(), partial = new ArrayList<>();
        private String language = "";
        private long decoder, skipped;
        private short[] pending;
        private int used;
        private double pause = -1, probability = -1;
        private Result last;

        private Stream(String code, boolean live) {
            this.live = live;
            if (AUTO.equals(code) && pack.languages.size() > 1) {
                pending = new short[SAMPLE_RATE * (live ? 4 : 12)];
            } else {
                select(AUTO.equals(code) ? pack.languages.get(0) : code);
            }
        }

        private void select(String code) {
            decoder = beginNative(handle, code, beam, live);
            if (decoder == 0) throw new IllegalStateException("Could not start decoder");
            language = code;
        }

        private void ensureActive() {
            if (active != this) throw new IllegalStateException("Stream closed");
        }

        public Result push(short[] pcm) { return push(pcm, 0, pcm.length); }

        public Result push(short[] pcm, int offset, int count) {
            synchronized (OfflineVoice.this) {
                ensureActive();
                if (offset < 0 || count < 0 || offset > pcm.length - count)
                    throw new IndexOutOfBoundsException("PCM range");
                accept(pcm, offset, count);
                if (last == null) last = new Result(this, false);
                return last;
            }
        }

        private void accept(short[] pcm, int offset, int count) {
            while (count > 0) {
                int n = Math.min(count, SAMPLE_RATE);
                if (pending != null) {
                    n = Math.min(n, pending.length - used);
                    System.arraycopy(pcm, offset, pending, used, n);
                    used += n;
                    if (used == pending.length) choose(false);
                } else {
                    events(feedNative(decoder, pcm, offset, n));
                }
                offset += n;
                count -= n;
            }
        }

        // Choose once. Keep overlap across silent windows and restore original timestamps.
        private void choose(boolean end) {
            String code = detect(pending, used);
            if (!code.isEmpty()) {
                select(code);
                short[] buffered = pending;
                pending = null;
                last = null;
                accept(buffered, 0, used);
            } else if (!end) {
                int keep = SAMPLE_RATE;
                skipped += used - keep;
                System.arraycopy(pending, used - keep, pending, 0, keep);
                used = keep;
            }
        }

        private void append(List<Word> to, JSONArray a) throws JSONException {
            for (int i = 0; i < a.length(); ++i)
                to.add(new Word(a.getJSONObject(i), (double) skipped / SAMPLE_RATE));
        }

        private void events(byte[] json) {
            if (json.length == 2 && json[0] == '[' && json[1] == ']') return;
            try {
                JSONArray batch = new JSONArray(new String(json, StandardCharsets.UTF_8));
                for (int i = 0; i < batch.length(); ++i) {
                    JSONObject e = batch.getJSONObject(i);
                    String type = e.getString("type");
                    if ("replace".equals(type) || "commit".equals(type)) {
                        if ("replace".equals(type)) committed.clear();
                        partial.clear();
                        append(committed, e.getJSONArray("words"));
                    } else if ("partial".equals(type)) {
                        partial.clear();
                        append(partial, e.getJSONArray("open"));
                        append(partial, e.getJSONArray("tail"));
                    } else if ("eou".equals(type)) {
                        pause = e.getDouble("at") + (double) skipped / SAMPLE_RATE;
                        probability = e.getDouble("p");
                    }
                    last = null;
                }
            } catch (JSONException e) {
                throw new IllegalStateException("Invalid TinyASR event", e);
            }
        }

        /** Flush and release this stream. A new stream can then use the same engine. */
        public Result finish() {
            synchronized (OfflineVoice.this) {
                ensureActive();
                try {
                    if (pending != null) choose(true);
                    if (decoder != 0) events(feedNative(decoder, null, 0, 0));
                    partial.clear();
                    return new Result(this, true);
                } finally {
                    close();
                }
            }
        }

        /** Cancel without flushing. Safe to call after finish. */
        @Override public void close() {
            synchronized (OfflineVoice.this) {
                if (active != this) return;
                if (decoder != 0) endNative(decoder);
                decoder = 0;
                pending = null;
                committed.clear();
                partial.clear();
                last = null;
                active = null;
            }
        }
    }

    @Override public synchronized void close() {
        if (active != null) active.close();
        if (handle != 0) releaseNative(handle);
        handle = 0;
    }

    private static native long openNative(byte[] path, byte[] vad, byte[] para, int threads) throws IOException;
    private static native boolean loadLidNative(long handle, byte[] lid, byte[] vad);
    private static native String detectNative(long handle, short[] pcm, int count);
    private static native long beginNative(long handle, String lang, int beam, boolean live);
    private static native byte[] feedNative(long decoder, short[] pcm, int offset, int count);
    private static native void endNative(long decoder);
    private static native void releaseNative(long handle);
}
