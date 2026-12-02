package ai.kiwami.app

import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Send
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.DeleteSweep
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch

data class Msg(val user: Boolean, val text: String)

const val DEFAULT_URL =
    "https://huggingface.co/litert-community/Qwen2.5-1.5B-Instruct/resolve/main/Qwen2.5-1.5B-Instruct_multi-prefill-seq_q8_ekv1280.task"

const val SYSTEM = "あなたは「極AI」です。ユーザーの言語で、正確・簡潔・親切に答えてください。分からないことは推測せず正直に言ってください。"

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val engine = Engine(applicationContext)
        setContent { KiwamiTheme { App(engine) } }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun KiwamiTheme(content: @Composable () -> Unit) {
    val ctx = LocalContext.current
    val dark = isSystemInDarkTheme()
    val scheme = when {
        Build.VERSION.SDK_INT >= 31 -> if (dark) dynamicDarkColorScheme(ctx) else dynamicLightColorScheme(ctx)
        dark -> darkColorScheme()
        else -> expressiveLightColorScheme()
    }
    MaterialExpressiveTheme(colorScheme = scheme, motionScheme = MotionScheme.expressive(), content = content)
}

/** ChatML形式（Qwen系）でプロンプトを構築。直近の履歴のみ保持してコンテキストに収める。 */
fun buildPrompt(history: List<Msg>): String = buildString {
    append("<|im_start|>system\n$SYSTEM<|im_end|>\n")
    for (m in history.takeLast(8)) {
        append("<|im_start|>${if (m.user) "user" else "assistant"}\n${m.text}<|im_end|>\n")
    }
    append("<|im_start|>assistant\n")
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun App(engine: Engine) {
    val scope = rememberCoroutineScope()
    var ready by remember { mutableStateOf(engine.hasModel()) }
    val msgs = remember { mutableStateListOf<Msg>() }
    var input by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var progress by remember { mutableStateOf<Float?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var url by remember { mutableStateOf(DEFAULT_URL) }
    val list = rememberLazyListState()

    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) scope.launch {
            progress = -1f; error = null
            runCatching { engine.import(uri) }.onFailure { error = it.message }
            progress = null; ready = engine.hasModel()
        }
    }

    Scaffold(
        topBar = {
            LargeFlexibleTopAppBar(
                title = { Text("極AI", fontWeight = FontWeight.Black) },
                subtitle = { Text("オフライン・無料・無制限") },
                actions = {
                    if (ready) IconButton(onClick = { msgs.clear() }) { Icon(Icons.Rounded.DeleteSweep, "履歴を消去") }
                }
            )
        },
        bottomBar = {
            if (ready) Surface(tonalElevation = 3.dp) {
                Row(
                    Modifier.fillMaxWidth().navigationBarsPadding().imePadding().padding(12.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    OutlinedTextField(
                        value = input, onValueChange = { input = it },
                        modifier = Modifier.weight(1f), placeholder = { Text("何でも聞いてください") },
                        shape = RoundedCornerShape(28.dp), maxLines = 5
                    )
                    Spacer(Modifier.width(8.dp))
                    FilledIconButton(
                        enabled = !busy && input.isNotBlank(),
                        modifier = Modifier.size(56.dp),
                        shapes = IconButtonDefaults.shapes(),
                        onClick = {
                            val q = input.trim(); input = ""
                            msgs += Msg(true, q)
                            val prompt = buildPrompt(msgs)
                            msgs += Msg(false, "")
                            val idx = msgs.lastIndex
                            busy = true
                            scope.launch {
                                runCatching {
                                    engine.generate(prompt) { msgs[idx] = Msg(false, it.replace("<|im_end|>", "")) }
                                }.onFailure { msgs[idx] = Msg(false, "エラー: ${it.message}") }
                                busy = false
                            }
                        }
                    ) { Icon(Icons.AutoMirrored.Rounded.Send, "送信") }
                }
            }
        }
    ) { pad ->
        if (!ready) {
            Column(
                Modifier.padding(pad).fillMaxSize().padding(24.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                Icon(Icons.Rounded.AutoAwesome, null, Modifier.size(64.dp), tint = MaterialTheme.colorScheme.primary)
                Text("AIモデルを準備します", style = MaterialTheme.typography.headlineMediumEmphasized)
                Text("初回だけモデル（約1.6GB）をダウンロードします。以降は通信なし・無料・回数無制限で動きます。Wi-Fi推奨。")
                OutlinedTextField(url, { url = it }, label = { Text("モデルURL (.task)") }, modifier = Modifier.fillMaxWidth())
                when (val p = progress) {
                    null -> {}
                    -1f -> LoadingIndicator()
                    else -> {
                        LinearWavyProgressIndicator(progress = { p }, modifier = Modifier.fillMaxWidth())
                        Text("${(p * 100).toInt()}%")
                    }
                }
                error?.let { Text("失敗: $it", color = MaterialTheme.colorScheme.error) }
                Button(
                    enabled = progress == null,
                    shapes = ButtonDefaults.shapes(),
                    modifier = Modifier.fillMaxWidth().height(56.dp),
                    onClick = {
                        error = null; progress = 0f
                        scope.launch {
                            runCatching { engine.download(url) { progress = it } }.onFailure { error = it.message }
                            progress = null; ready = engine.hasModel()
                        }
                    }
                ) { Icon(Icons.Rounded.Download, null); Spacer(Modifier.width(8.dp)); Text("ダウンロード") }
                OutlinedButton(
                    enabled = progress == null,
                    shapes = ButtonDefaults.shapes(),
                    modifier = Modifier.fillMaxWidth().height(56.dp),
                    onClick = { picker.launch(arrayOf("*/*")) }
                ) { Icon(Icons.Rounded.FolderOpen, null); Spacer(Modifier.width(8.dp)); Text("端末の .task ファイルを選ぶ") }
            }
        } else {
            LaunchedEffect(msgs.size, msgs.lastOrNull()?.text?.length) {
                if (msgs.isNotEmpty()) list.animateScrollToItem(msgs.lastIndex)
            }
            LazyColumn(
                Modifier.padding(pad).fillMaxSize(), state = list,
                contentPadding = PaddingValues(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                items(msgs) { m ->
                    Box(Modifier.fillMaxWidth(), contentAlignment = if (m.user) Alignment.CenterEnd else Alignment.CenterStart) {
                        Surface(
                            color = if (m.user) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainerHigh,
                            shape = RoundedCornerShape(
                                topStart = 24.dp, topEnd = 24.dp,
                                bottomStart = if (m.user) 24.dp else 6.dp, bottomEnd = if (m.user) 6.dp else 24.dp
                            ),
                            modifier = Modifier.widthIn(max = 320.dp).animateContentSize()
                        ) {
                            if (m.text.isEmpty()) LoadingIndicator(Modifier.padding(8.dp).size(36.dp))
                            else Text(m.text, Modifier.padding(14.dp))
                        }
                    }
                }
            }
        }
    }
}
