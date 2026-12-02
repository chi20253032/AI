package ai.kiwami.app

import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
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
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.text.withStyle
import kotlinx.coroutines.launch

data class Msg(val user: Boolean, val text: String)

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val engine = Engine()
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

@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun App(engine: Engine) {
    val scope = rememberCoroutineScope()
    val msgs = remember { mutableStateListOf<Msg>() }
    var input by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    val list = rememberLazyListState()

    Scaffold(
        topBar = {
            LargeFlexibleTopAppBar(
                title = { Text("極AI", fontWeight = FontWeight.Black) },
                subtitle = { Text("学習ゼロ・記号推論＋検索＋文章生成・無料") },
                actions = {
                    IconButton(onClick = { msgs.clear() }) { Icon(Icons.Rounded.DeleteSweep, "履歴を消去") }
                }
            )
        },
        bottomBar = {
            Surface(tonalElevation = 3.dp) {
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
                            msgs += Msg(false, "")
                            val idx = msgs.lastIndex
                            busy = true
                            scope.launch {
                                runCatching {
                                    msgs[idx] = Msg(false, engine.answer(q))
                                }.onFailure { msgs[idx] = Msg(false, "エラー: ${it.message}") }
                                busy = false
                            }
                        }
                    ) { Icon(Icons.AutoMirrored.Rounded.Send, "送信") }
                }
            }
        }
    ) { pad ->
        if (msgs.isEmpty()) Column(
            Modifier.padding(pad).fillMaxSize().padding(24.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Icon(Icons.Rounded.AutoAwesome, null, Modifier.size(64.dp), tint = MaterialTheme.colorScheme.primary)
            Text("学習しないAI", style = MaterialTheme.typography.headlineMediumEmphasized)
            Text("計算・方程式・単位換算・日付は記号エンジンが厳密に解きます。それ以外はWikipediaで調べ、集めた事実から文章を新しく組み立てます。\n\n例:\n・(3+4)*12^2\n・x^2-5x+6=0\n・100マイルは何km\n・今日から100日後\n・光合成とは\n・それはいつ発見された？\n・ウイルスと細菌の違い\n・すべての鳥は動物。ペンギンは鳥。ペンギンは動物？")
        }
        run {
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
                            else androidx.compose.foundation.text.selection.SelectionContainer { Text(bold(m.text), Modifier.padding(14.dp)) }
                        }
                    }
                }
            }
        }
    }
}

fun bold(t: String) = androidx.compose.ui.text.buildAnnotatedString {
    t.split("**").forEachIndexed { i, part ->
        if (i % 2 == 1) withStyle(androidx.compose.ui.text.SpanStyle(fontWeight = FontWeight.Bold)) { append(part) } else append(part)
    }
}
