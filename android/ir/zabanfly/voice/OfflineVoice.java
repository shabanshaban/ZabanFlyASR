package ir.zabanfly.voice;

import java.io.Closeable;
import java.io.File;
import java.io.IOException;
import java.util.Objects;

/**
 * Local, one-shot speech recognition. All calls are synchronous.
 * Open once and transcribe on a background thread. Close when leaving the session.
 */
public final class OfflineVoice implements Closeable {
    static { System.loadLibrary("zfvoice"); }
    public static final int SAMPLE_RATE = 16000;
    public static final int MAX_SAMPLES = SAMPLE_RATE * 15;
    public final VoiceModels.Pack pack;
    private long handle;

    /** Pass a compressed, unmodified model held in private storage. */
    public OfflineVoice(File model) throws IOException {
        pack = VoiceModels.identify(Objects.requireNonNull(model, "model"));
        handle = openNative(model.getAbsolutePath());
        if (handle == 0)
            throw new IOException("Failed to open model");
    }

    public String transcribe(short[] monoPcm16) {
        return transcribe(monoPcm16, pack.languages.get(0));
    }
    /** 0.2 to 15 seconds of mono signed 16-bit PCM. Empty result for silence. */
    public synchronized String transcribe(short[] monoPcm16, String language) {
        if (handle == 0)
            throw new IllegalStateException("Voice session is closed");
        Objects.requireNonNull(monoPcm16, "monoPcm16");
        int lang = pack.languages.indexOf(language);
        if (lang < 0)
            throw new IllegalArgumentException("Expected one of " + pack.languages);
        if (monoPcm16.length < 3200 || monoPcm16.length > MAX_SAMPLES) {
            throw new IllegalArgumentException("Input must be 0.2 to 15 s at 16 kHz, mono");
        }
        byte[] text = recognizeNative(handle, monoPcm16, lang);
        return new String(text, java.nio.charset.StandardCharsets.UTF_8);
    }
    @Override
    public synchronized void close() {
        if (handle != 0) {
            releaseNative(handle);
            handle = 0;
        }
    }
    private static native long openNative(String path) throws IOException;
    private static native byte[] recognizeNative(long handle, short[] samples, int lang);
    private static native void releaseNative(long handle);
}
