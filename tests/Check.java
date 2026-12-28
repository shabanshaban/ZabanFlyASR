import ir.zabanfly.voice.OfflineVoice;
import ir.zabanfly.voice.VoiceModels;
import ir.zabanfly.voice.VoiceModels.Pack;
import java.io.*;
import java.util.*;

public final class Check {
    static void require(boolean ok) {
        if (!ok)
            throw new AssertionError();
    }
    public static void main(String[] args) throws Exception {
        File models = new File(args[0]);
        File scratch = java.nio.file.Files.createTempDirectory("asr-test").toFile();
        VoiceModels cache = new VoiceModels(scratch);
        Pack p = VoiceModels.find("en-fa");
        try (InputStream input = new FileInputStream(new File(models, p.fileName))) {
            require(cache.install(input, null) == p);
        }
        try (InputStream input = new FileInputStream(new File(models, p.fileName))) {
            cache.install(input, (done, total) -> done < 64000);
            throw new AssertionError();
        } catch (InterruptedIOException expected) {
        }
        try {
            cache.install(new ByteArrayInputStream(new byte[2400]), null);
            throw new AssertionError();
        } catch (IOException expected) {
        }
        require(VoiceModels.identify(cache.file(p)) == p && scratch.list().length == 1);
        require(cache.download(p, null).equals(cache.file(p)));
        cache.remove(p);
        require(!cache.installed(p));
        require(scratch.delete());
        System.out.println("PASS import, cached reuse, cancelled import, invalid data, removal");
        Set<String> langs = new HashSet<>();
        short[] silence = new short[3200];
        short[] signal = new short[6400];
        for (int i = 0; i < signal.length; i++)
            signal[i] = (short)(1200 * Math.sin(.07 * i));
        int count = 0;
        for (Pack pack : VoiceModels.ALL) {
            File f = new File(models, pack.fileName);
            OfflineVoice asr = new OfflineVoice(f);
            try {
                require(asr.pack == pack);
                for (String code : pack.languages) {
                    require(asr.transcribe(silence, code).isEmpty());
                    langs.add(code);
                }
                try {
                    asr.transcribe(signal, "xx-Invalid");
                    throw new AssertionError();
                } catch (IllegalArgumentException expected) {
                }
                try {
                    asr.transcribe(new short[3199]);
                    throw new AssertionError();
                } catch (IllegalArgumentException expected) {
                }
                asr.transcribe(signal, pack.languages.get(pack.languages.size() - 1));
            } finally {
                asr.close();
                asr.close();
            }
            try {
                asr.transcribe(signal);
                throw new AssertionError();
            } catch (IllegalStateException expected) {
            }
            System.out.println("PASS " + (++count) + " " + pack.id + " " + pack.languages);
        }
        System.out.println("Verified " + count + " models and " + langs.size() +
                           " distinct language/variant codes.");
    }
}
