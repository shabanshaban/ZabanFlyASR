import ir.zabanfly.voice.OfflineVoice;
import ir.zabanfly.voice.OfflineVoice.Result;
import ir.zabanfly.voice.OfflineVoice.Stream;
import java.io.File;
import java.nio.*;
import java.nio.file.Files;
import java.util.Arrays;

public final class Speech {
    static void check(boolean pass) { if (!pass) throw new AssertionError(); }
    static short[] read(File root, String code) throws Exception {
        byte[] bytes = Files.readAllBytes(new File(root, code + ".pcm").toPath());
        short[] audio = new short[bytes.length / 2];
        ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN).asShortBuffer().get(audio);
        return audio;
    }
    static void validate(Result r, String code, String mode) {
        System.out.println(mode + " / " + r.language + " / " + r.words.size() + " / " + r.text);
        check(code.equals(r.language) && r.finished && !r.words.isEmpty() && r.partialWords.isEmpty());
        check(r.text.matches(code.equals("fa") ? "(?s).*[؀-ۿ].*" : "(?s).*[a-zA-Z].*"));
        for (OfflineVoice.Word w : r.words) check(w.startSeconds >= 0 && w.endSeconds >= w.startSeconds);
    }
    public static void main(String[] args) throws Exception {
        File dir = new File(args[0]);
        try (OfflineVoice engine = new OfflineVoice(new File(dir, "en-fa.tzf.gz"))) {
            check(engine.detectLanguage(new short[64000]).isEmpty());
            check(engine.transcribe(new short[200000], "auto").isEmpty());
            for (String code : Arrays.asList("en","fa")) {
                short[] pcm = read(dir, code);
                String detected = engine.detectLanguage(pcm);
                System.out.println("TinyLID " + code + " -> " + detected);
                check(code.equals(detected));
                validate(engine.transcribeDetailed(pcm, "auto"), code, "file");
                try (Stream s = engine.startStream("auto")) {
                    boolean partial = false;
                    for (int i=0; i<pcm.length; i+=2560) {
                        Result r = s.push(pcm, i, Math.min(pcm.length-i, 2560));
                        if (!r.partialText.isEmpty()) partial=true;
                    }
                    validate(s.finish(), code, "live");
                    check(partial);
                    try { s.finish(); throw new AssertionError(); } catch (IllegalStateException expected) {}
                }
            }
            short[] en = read(dir, "en");
            try (Stream file = engine.startFile("en")) {
                for (int i=0; i<3; i++) {
                    file.push(en);
                    file.push(new short[16000]);
                }
                Result r = file.finish();
                validate(r, "en", "long");
                check(r.words.get(r.words.size()-1).endSeconds > 15);
            }
            Stream cancelled = engine.startStream("en");
            try { engine.startFile("fa"); throw new AssertionError(); } catch (IllegalStateException expected) {}
            try { cancelled.push(en, -1, 100); throw new AssertionError(); } catch (IndexOutOfBoundsException expected) {}
            engine.close();
            try { cancelled.push(en); throw new AssertionError(); } catch (IllegalStateException expected) {}
        }
        System.out.println("PASS speech, live partials, timestamps, long input and lifecycle");
    }
}
