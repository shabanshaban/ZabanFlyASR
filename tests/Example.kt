import ir.zabanfly.voice.OfflineVoice
import ir.zabanfly.voice.VoiceModels
import java.io.File

// Run on a worker thread. The caller supplies a private directory and 16 kHz mono PCM16.
fun transcribe(privateDir: File, pcm: ShortArray): OfflineVoice.Result {
    val store = VoiceModels(privateDir)
    val pack = requireNotNull(VoiceModels.find("en-fa"))
    val model = store.download(pack, null)
    return OfflineVoice(model).use { engine ->
        engine.transcribeDetailed(pcm, OfflineVoice.AUTO)
    }
}

fun live(engine: OfflineVoice, chunks: Sequence<ShortArray>, show: (String) -> Unit): OfflineVoice.Result {
    return engine.startStream("en").use { stream ->
        for (chunk in chunks) show(stream.push(chunk).text)
        stream.finish()
    }
}
