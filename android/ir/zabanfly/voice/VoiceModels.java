package ir.zabanfly.voice;

import java.io.*;
import java.net.*;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.*;

/** Synchronous model store. Use on an I/O worker. One trusted catalog for every host app. */
public final class VoiceModels {
    public static final String SOURCE = "https://huggingface.co/TelegramMessenger/TinyASR/" +
                                        "resolve/0b8ad96c026b90e3d47e20fa2b3d7b0c87a68239/models/";
    private static final String MIRROR =
        "https://raw.githubusercontent.com/dkaraush/tinyasr/c2e03f26442ab2e4b9e14c3919a85eede2f86d84/models/";
    public static final class Pack {
        public final String id, fileName, sha256;
        public final long bytes;
        public final List<String> languages;
        private Pack(String id, long bytes, String sha, String[] codes) {
            this.id = id;
            this.bytes = bytes;
            this.sha256 = sha;
            fileName = id + ".tzf.gz";
            languages = Collections.unmodifiableList(Arrays.asList(codes));
        }
    }

    private static long maxBytes;
    private static final Map<String, Pack> index = new LinkedHashMap<>();
    private static void add(String id, long bytes, String sha, String... codes) {
        index.put(id, new Pack(id, bytes, sha, codes));
        maxBytes = Math.max(maxBytes, bytes);
    }
    public static final List<Pack> ALL;
    static {
        add("en-fa", 30111631L, "026ec5da9f9eede7619f2c18e1fe2766a389dd6368f998572d2edc7cb9e36411",
            "en", "fa");
        add("en-ru-uk", 33400935L,
            "5215d4e6c90b9c119f1267862d83833ba5b6ea9c28c5df4ebefe4265e26f2f53", "en", "ru", "uk");
        add("fa", 35815690L, "88dce8f9af55e337f325834222808017fe5764a35e5a8ac52375b4779808e71f",
            "fa");
        add("fr-de", 32274593L, "bad824503ae2250abab9004e36e863746e540209e01200a2294314e185a6b226",
            "fr", "de");
        add("tr-az", 31313496L, "8c24de3262e4615cb0734a32be7ebf9e48eaddf60d9a9bfd4f95d16bb0691a78",
            "tr", "az");
        add("ar", 31288180L, "ab77dcb6a17fd2b4b0d0ecf1534f6b1147ab28dbabcd6e5a4c4340bdd5eeb4e3",
            "ar", "ar-EG", "ar-Levantine", "ar-Gulf", "ar-IQ", "ar-MA", "ar-DZ", "ar-TN", "ar-LY",
            "ar-SD", "ar-YE", "ar-MR");
        add("en-es-it-pt", 32201841L,
            "7f2dcfcf16abd076769291aff538afa48ae08697c1ec69b90c7b9896f28b2e20", "en", "es", "it",
            "pt");
        add("zh", 37248428L, "533cd1ccf30fc6f4e0308dfa81f80f0323bacc51a927c1850a24e7a8e176bb59",
            "zh-Hans", "zh-Hant");
        add("ja", 38764152L, "a45ae9ceefd835f445129186d305162ee40a2c7603b2c8bd762e4a51cbb303d7",
            "ja", "ja-Hira", "ja-Kana");
        add("ko", 37771646L, "90628502ceb88b0d06f7d47a0d01f2a2c5be7ff5df940050c8a58837396a24f0",
            "ko");
        add("ku", 36787158L, "142e1985f19571e75761fecd7d40d27d67f6c21090e4245cdebbb28205b08ae8",
            "ku-Kurmanji", "ku-Sorani");
        add("hi-mr-ur", 31845582L,
            "e3e961db0dfb0fc7508b70015280a1e7aae97d5a458840ca08b7d475e59a94ed", "hi", "hi-Deva",
            "mr", "mr-Deva", "ur");
        add("am", 36730123L, "51a75b6df8bdc1b1d220015c5a9849499dfe63b8e1c59b7e9d4fa5777f6bb827",
            "am");
        add("be", 36771925L, "550c75a2e67f7d9a8f9a294a30d174ea3d4e6823035ce7905581f034c406f744",
            "be");
        add("bg-sr-hr-bs-sl-mk", 36792910L,
            "5a0818f88129b4ca15a6e5684901329a056661d9b8b8025d69ac8bb242d9d189", "bg", "sr",
            "sr_latn", "hr", "bs", "sl", "mk");
        add("bn", 35834382L, "acf676cdf33b97072f83224a5af7af105f1a4d86d7e448b6a4afc5d387cba791",
            "bn");
        add("el", 35845004L, "d3f8672c1908d2bcc34c92ee33b32ea89deea0c0e94559b923d5b4a7f3cc2361",
            "el");
        add("en-km", 30127841L, "3c967ecf85208ef859f8610084df306b844f01a82f072aeda1413f960774d590",
            "en", "km");
        add("gu-bn-pa-si-or-as", 38290793L,
            "5199fb8981ed019731d7baa1b078043607814b9c10ee76f0ef741a4583d9c83d", "gu", "bn", "pa",
            "si", "or", "as");
        add("he", 37799563L, "dcda824d137c690816796803af6dfccaab82beb3a1d9387e446803b12aa2d365",
            "he");
        add("hu-fi-et", 37774766L,
            "1a9748a89206e1dd0d34111d36e9c26e6ce81118da9258287601adcaaebca353", "hu", "fi", "et");
        add("id-ms", 31307736L, "5f4dc3a9a59b4ffbac3dfcef3cbd487c1859cb3967f38c1400e7a85230ae7eac",
            "id", "ms");
        add("ka-hy", 36813389L, "28977ea8f4dae34968e1bc8f717dc8c34773fdbad97e5991c4fa369e22e5d73b",
            "ka", "hy");
        add("kk-ky", 37766858L, "9af0bc3bb49824d7c5e02a9f81118b19d5d8984af75479a8ab18e8e0ccc7bd12",
            "kk", "ky");
        add("lt-lv", 36807639L, "908d833e27a77289c20ff114b9567e45836d33eb7b79af037df649906b7d6991",
            "lt", "lv");
        add("mn", 36715471L, "4ad0c074a4996f2e7de27a96504b5967fb53dc218b1c701c7c7b34d87f50f295",
            "mn");
        add("my", 35838550L, "d0deec7b8c745e5f66424c3b98e745d300b0c5f881372a040216dfcbdffda7ce",
            "my");
        add("nl-sv-no-da-is-af", 38278216L,
            "f3953e13b986071c11fc333ae6d9ca973fc0a67e9364fb5203e4ac7082e8d234", "nl", "sv",
            "no-Bokmål", "no-Nynorsk", "da", "is", "af");
        add("pl-cs-sk", 31813763L,
            "66ecf9a7b787e9dc77e8b1eb56357e38f309101ea8c531825b34961f8da891fd", "pl", "cs", "sk");
        add("ro-sq", 36809390L, "3ded1e7a2330cf38ebabbf1521d90f91ab6f3c32fbf01be009910fc190546d91",
            "ro", "sq");
        add("ta-te-kn-ml", 38749394L,
            "650a602c38c3472f0edc7aed79419fa059dc1b8887dc2e49e2333503add04853", "ta", "te", "kn",
            "ml");
        add("tg", 36742394L, "362f72d70df36b7c7dfeb78b440165d2c3035468dcb39eed0997aa371ebe2f69",
            "tg");
        add("th-lo", 36804870L, "0293cfe94a3a344c308365e348570427d6436f7bcc737da961d69eedc4c2b7d8",
            "th", "lo");
        add("tk", 36778359L, "17c8a03f92f6a80f3d20536fea81b685b8fe801f7b2226c767cf0f27fb27c967",
            "tk");
        add("tt-ba", 37754681L, "3417ec872ce7cd9fff0935534a01d788d05b66d5c3e1b6c84f2b46d020442052",
            "tt", "ba");
        add("uz", 34192838L, "28593eb4d94907077162a508c3953913e25ee1ae7e1c49888812e86e4a955546",
            "en", "uz-Latn", "uz-Latin-Russian", "uz-Cyrl");
        add("vi", 36794068L, "57435cb0ccc03aabd571b15fe550dcb5474f7abc75d4e7f541aaa7d5cf6d25fe",
            "vi");
        add("yue", 39728127L, "8e7cce5aed5c546930259bb7f0eb5073b72194c2a403775b5b30e00c32fec29e",
            "yue");

        ALL = Collections.unmodifiableList(new ArrayList<>(index.values()));
    }
    public static Pack find(String id) { return index.get(id); }

    /** Return false to cancel the transfer. Runs on the calling thread. */
    public interface Progress {
        boolean onProgress(long done, long total);
    }

    private final File directory;
    public VoiceModels(File privateDirectory) {
        directory = Objects.requireNonNull(privateDirectory, "directory");
    }
    public File file(Pack pack) { return new File(directory, pack.fileName); }
    /** A fast UI hint. The full digest is checked each time OfflineVoice opens the file. */
    public boolean installed(Pack pack) {
        File f = file(pack);
        return f.isFile() && f.length() == pack.bytes;
    }
    public synchronized void remove(Pack pack) throws IOException {
        File f = file(pack);
        if (f.exists() && !f.delete())
            throw new IOException("Cannot remove " + f.getName());
    }

    private static MessageDigest digest() {
        try {
            return MessageDigest.getInstance("SHA-256");
        } catch (NoSuchAlgorithmException e) {
            throw new AssertionError(e);
        }
    }
    private static Pack match(MessageDigest md, long size) throws IOException {
        StringBuilder h = new StringBuilder(64);
        for (byte b : md.digest())
            h.append(String.format(Locale.ROOT, "%02x", b & 255));
        for (Pack p : ALL)
            if (p.bytes == size && p.sha256.contentEquals(h))
                return p;
        throw new IOException("Unknown model or incorrect checksum");
    }
    public static Pack identify(File model) throws IOException {
        if (!model.isFile() || model.length() > maxBytes)
            throw new IOException("Invalid model file");
        MessageDigest sha = digest();
        long length = 0;
        try (InputStream in = new FileInputStream(model)) {
            byte[] buf = new byte[65536];
            for (int n; (n = in.read(buf)) != -1;) {
                length += n;
                if (length > maxBytes)
                    throw new IOException("Model too large");
                sha.update(buf, 0, n);
            }
        }
        return match(sha, length);
    }
    private static void check(Progress listener, long n, long size) throws InterruptedIOException {
        if (Thread.currentThread().isInterrupted() ||
            (listener != null && !listener.onProgress(n, size)))
            throw new InterruptedIOException("Cancelled");
    }
    /** The caller owns the stream. Works with a file picker, private server or packaged asset. */
    public synchronized Pack install(InputStream in, Progress progress) throws IOException {
        return save(in, null, progress);
    }
    private Pack save(InputStream in, Pack wanted, Progress listener) throws IOException {
        if (!directory.isDirectory() && !directory.mkdirs() && !directory.isDirectory())
            throw new IOException("Cannot create model directory");
        long count = 0, size = wanted == null ? 0 : wanted.bytes;
        long cap = size == 0 ? maxBytes : size;
        check(listener, 0, size);
        MessageDigest sha = digest();
        File tmp = File.createTempFile("voice-", ".part", directory);
        try {
            try (FileOutputStream dst = new FileOutputStream(tmp)) {
                byte[] buf = new byte[65536];
                for (int n; (n = in.read(buf)) != -1;) {
                    count += n;
                    if (count > cap)
                        throw new IOException("Oversized download");
                    dst.write(buf, 0, n);
                    sha.update(buf, 0, n);
                    check(listener, count, size);
                }
                dst.getFD().sync();
            }
            Pack got = match(sha, count);
            if (wanted != null && got != wanted)
                throw new IOException("Wrong language pack");
            check(listener, count, size);
            if (!tmp.renameTo(file(got)))
                throw new IOException("Cannot install model");
            return got;
        } finally {
            if (tmp.exists())
                tmp.delete();
        }
    }
    public synchronized File download(Pack pack, Progress listener) throws IOException {
        if (installed(pack)) {
            try {
                if (identify(file(pack)) == pack)
                    return file(pack);
            } catch (IOException damaged) { /* Replace only after verifying the new copy. */
            }
        }
        try {
            return fetch(pack, new URL(SOURCE + pack.fileName), listener);
        } catch (InterruptedIOException interrupted) {
            if (!(interrupted instanceof SocketTimeoutException))
                throw interrupted;
        } catch (IOException unavailable) { /* The fallback must match the same digest. */
        }
        return fetch(pack, new URL(MIRROR + pack.fileName), listener);
    }
    /**
     * Use an alternative HTTPS host without changing the catalog or trusting the host's filename.
     */
    public synchronized File fetch(Pack pack, URL url, Progress listener) throws IOException {
        for (int hops = 0; hops < 7; hops++) {
            check(listener, 0, pack.bytes);
            if (!"https".equals(url.getProtocol()))
                throw new IOException("HTTPS required");
            HttpURLConnection c = (HttpURLConnection)url.openConnection();
            try {
                c.setConnectTimeout(15000);
                c.setReadTimeout(30000);
                c.setRequestProperty("Accept-Encoding", "identity");
                c.setRequestProperty("User-Agent", "ZabanFlyASR/2.0 Android");
                c.setInstanceFollowRedirects(false);
                int status = c.getResponseCode();
                if (status == 301 || status == 302 || status == 303 || status == 307 ||
                    status == 308) {
                    String location = c.getHeaderField("Location");
                    if (location == null)
                        throw new IOException("Missing redirect");
                    url = new URL(url, location);
                    continue;
                }
                if (status != 200)
                    throw new IOException("HTTP " + status);
                try (InputStream in = c.getInputStream()) {
                    save(in, pack, listener);
                }
                return file(pack);
            } finally {
                c.disconnect();
            }
        }
        throw new IOException("Too many redirects");
    }
}
