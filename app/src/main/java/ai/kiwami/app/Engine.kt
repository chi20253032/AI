package ai.kiwami.app

import android.content.Context
import android.net.Uri
import com.google.mediapipe.tasks.genai.llminference.LlmInference
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/** オンデバイスLLMエンジン。完全オフライン・無料・回数無制限。 */
class Engine(private val ctx: Context) {
    val modelFile: File get() = File(ctx.filesDir, "model.task")
    private var llm: LlmInference? = null

    fun hasModel() = modelFile.exists() && modelFile.length() > 1_000_000

    suspend fun download(url: String, onProgress: (Float) -> Unit) = withContext(Dispatchers.IO) {
        val tmp = File(ctx.filesDir, "model.part")
        var conn = URL(url).openConnection() as HttpURLConnection
        conn.instanceFollowRedirects = true
        // 手動リダイレクト追跡（HF→CDN）
        var hops = 0
        while (conn.responseCode in 300..399 && hops++ < 5) {
            val loc = conn.getHeaderField("Location")
            conn.disconnect()
            conn = URL(URL(url), loc).openConnection() as HttpURLConnection
        }
        if (conn.responseCode != 200) error("HTTP ${conn.responseCode}")
        val total = conn.contentLengthLong
        conn.inputStream.use { input ->
            tmp.outputStream().use { out ->
                val buf = ByteArray(1 shl 16)
                var done = 0L
                while (true) {
                    val n = input.read(buf); if (n < 0) break
                    out.write(buf, 0, n); done += n
                    if (total > 0) onProgress(done.toFloat() / total)
                }
            }
        }
        close(); modelFile.delete(); tmp.renameTo(modelFile)
    }

    suspend fun import(uri: Uri) = withContext(Dispatchers.IO) {
        close()
        ctx.contentResolver.openInputStream(uri)!!.use { i -> modelFile.outputStream().use { i.copyTo(it) } }
    }

    private suspend fun ensure(): LlmInference = withContext(Dispatchers.IO) {
        llm ?: LlmInference.createFromOptions(
            ctx,
            LlmInference.LlmInferenceOptions.builder()
                .setModelPath(modelFile.absolutePath)
                .setMaxTokens(2048)
                .build()
        ).also { llm = it }
    }

    /** ストリーミング生成 */
    suspend fun generate(prompt: String, onPartial: (String) -> Unit): String {
        val engine = ensure()
        return suspendCancellableCoroutine { cont ->
            val sb = StringBuilder()
            try {
                engine.generateResponseAsync(prompt) { partial, done ->
                    sb.append(partial)
                    onPartial(sb.toString())
                    if (done && cont.isActive) cont.resume(sb.toString())
                }
            } catch (e: Throwable) {
                if (cont.isActive) cont.resumeWithException(e)
            }
        }
    }

    fun close() { llm?.close(); llm = null }
}
