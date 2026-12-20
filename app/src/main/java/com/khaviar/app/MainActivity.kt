package com.khaviar.app

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Bundle
import android.view.WindowManager
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Call
import androidx.compose.material.icons.rounded.CallEnd
import androidx.compose.material.icons.rounded.ChatBubble
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.Email
import androidx.compose.material.icons.rounded.GroupAdd
import androidx.compose.material.icons.rounded.Groups
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Logout
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.Send
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Wifi
import androidx.compose.material.icons.rounded.WifiOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import kotlinx.coroutines.delay
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private val BgTop = Color(0xFF061A19)
private val BgBottom = Color(0xFF0B2C2A)
private val CardBg = Color(0xFF10322F)
private val Accent = Color(0xFF3CE6CE)
private val AccentDeep = Color(0xFF0E8F80)
private val AccentSoft = Color(0xFF1A5751)
private val TextMain = Color(0xFFEAFBF7)
private val TextDim = Color(0xFF93BFB9)
private val Coral = Color(0xFFFF7C6B)
private val JoinedGreen = Color(0xFF3BE08F)

const val DEVELOPER_EMAIL = "sarbazvatan1396@gmail.com"
const val APP_VERSION = "2.2.0"

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // A walkie-talkie session should not stop when the screen dims.
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        setContent {
            KhaviarTheme {
                KhaviarApp()
            }
        }
    }
}

@Composable
private fun KhaviarTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = darkColorScheme(
            primary = Accent,
            onPrimary = Color(0xFF04211E),
            secondary = AccentSoft,
            background = BgTop,
            surface = CardBg,
            onSurface = TextMain
        ),
        content = content
    )
}

@Composable
fun KhaviarApp() {
    val context = LocalContext.current
    val prefs = remember { context.getSharedPreferences("khaviar-walkie", android.content.Context.MODE_PRIVATE) }

    var username by remember { mutableStateOf(prefs.getString("username", "").orEmpty()) }
    var joined by remember { mutableStateOf(false) }
    var peers by remember { mutableStateOf<List<NearPeer>>(emptyList()) }
    var speaking by remember { mutableStateOf<Set<String>>(emptySet()) }
    var amplitude by remember { mutableFloatStateOf(0f) }
    var transmitting by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    var status by remember { mutableStateOf("") }
    var messages by remember { mutableStateOf<List<NearMessage>>(emptyList()) }
    var unread by remember { mutableIntStateOf(0) }
    var chatOpen by remember { mutableStateOf(false) }
    var showProfile by remember { mutableStateOf(false) }
    var showAbout by remember { mutableStateOf(false) }
    var pendingTalk by remember { mutableStateOf(false) }
    var micGranted by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) ==
                PackageManager.PERMISSION_GRANTED
        )
    }

    // Keeps Wi-Fi/status indicators fresh while the app is visible.
    var tick by remember { mutableLongStateOf(0L) }
    val chatOpenRef = rememberUpdatedState(chatOpen)

    val permissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        micGranted = granted
        if (granted) {
            if (pendingTalk) status = "حالا دکمهٔ صحبت را نگه دار."
        } else {
            status = "بدون اجازهٔ میکروفون نمی‌توانی صحبت کنی."
        }
        pendingTalk = false
    }

    val requestMic = {
        pendingTalk = false
        permissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
    }

    val walkie = remember(joined, username) {
        if (!joined || username.isBlank()) null
        else LanWalkie(
            context = context,
            username = username,
            onPeers = { peers = it },
            onSpeaking = { speaking = it },
            onTextMessage = { message ->
                messages = messages + message
                if (!chatOpenRef.value) unread += 1
            },
            onAmplitude = { amplitude = it },
            onTalkingChanged = { transmitting = it },
            onBusyChanged = { busy = it },
            onStatus = { status = it }
        )
    }

    DisposableEffect(walkie) {
        walkie?.start()
        onDispose {
            walkie?.stop()
            transmitting = false
        }
    }

    LaunchedEffect(Unit) {
        while (true) {
            tick = System.currentTimeMillis()
            delay(1000)
        }
    }

    // Reading `tick` re-evaluates Wi-Fi state once a second.
    val wifi = remember(tick) { isOnWifi(context) }

    BackHandler(enabled = chatOpen) { chatOpen = false }

    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
        Box(
            Modifier
                .fillMaxSize()
                .background(Brush.verticalGradient(listOf(BgTop, BgBottom)))
        ) {
            if (!joined) {
                LoginScreen(
                    name = username,
                    onName = { username = it.take(20) },
                    wifi = wifi,
                    micGranted = micGranted,
                    status = status,
                    onRequestMic = requestMic,
                    onAbout = { showAbout = true },
                    onJoin = {
                        val clean = username.trim().replace("|", " ").take(20)
                        if (clean.length < 2) {
                            status = "نام کاربری باید حداقل ۲ حرف باشد."
                        } else {
                            username = clean
                            prefs.edit().putString("username", clean).apply()
                            status = ""
                            joined = true
                        }
                    }
                )
            } else if (chatOpen) {
                ChatScreen(
                    peers = peers,
                    messages = messages,
                    status = status,
                    onBack = { chatOpen = false },
                    onSend = { raw ->
                        val sent = walkie?.sendText(raw)
                        if (sent != null) messages = messages + sent
                        else status = "ارسال پیام انجام نشد."
                        sent != null
                    }
                )
            } else {
                WalkieScreen(
                    username = username,
                    peers = peers,
                    speaking = speaking,
                    transmitting = transmitting,
                    busy = busy,
                    amplitude = amplitude,
                    wifi = wifi,
                    status = status,
                    micGranted = micGranted,
                    unread = unread,
                    onChat = {
                        chatOpen = true
                        unread = 0
                    },
                    onTalkStart = {
                        if (!micGranted) {
                            pendingTalk = true
                            permissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
                            false
                        } else {
                            val started = walkie?.startTalking() == true
                            if (!started && walkie?.isBusy() == true) {
                                status = "الان یکی از اطرافیان صحبت می‌کند؛ کمی صبر کن."
                            }
                            started
                        }
                    },
                    onTalkStop = { walkie?.stopTalking() },
                    onRequestMic = requestMic,
                    onProfile = { showProfile = true },
                    onAbout = { showAbout = true }
                )
            }
        }

        if (showProfile) {
            ProfileDialog(
                username = username,
                onDismiss = { showProfile = false },
                onAbout = {
                    showProfile = false
                    showAbout = true
                },
                onSave = { newName ->
                    val clean = newName.trim().replace("|", " ").take(20)
                    if (clean.length >= 2) {
                        username = clean
                        prefs.edit().putString("username", clean).apply()
                        status = "نام کاربری به «$clean» تغییر کرد."
                    }
                    showProfile = false
                },
                onLeave = {
                    joined = false
                    showProfile = false
                    peers = emptyList()
                    speaking = emptySet()
                    transmitting = false
                    busy = false
                    amplitude = 0f
                    messages = emptyList()
                    unread = 0
                    chatOpen = false
                    status = ""
                }
            )
        }

        if (showAbout) {
            AboutDialog(onDismiss = { showAbout = false })
        }
    }
}

// --------------------------------------------------------------------- login

@Composable
private fun LoginScreen(
    name: String,
    onName: (String) -> Unit,
    wifi: Boolean,
    micGranted: Boolean,
    status: String,
    onRequestMic: () -> Unit,
    onAbout: () -> Unit,
    onJoin: () -> Unit
) {
    Column(
        Modifier
            .fillMaxSize()
            .statusBarsPadding()
            .navigationBarsPadding()
            .imePadding()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 26.dp, vertical = 30.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Box(
            Modifier
                .size(96.dp)
                .shadow(26.dp, CircleShape)
                .clip(CircleShape)
                .background(Brush.linearGradient(listOf(Accent, AccentDeep))),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                Icons.Rounded.Mic,
                contentDescription = null,
                tint = Color(0xFF04211E),
                modifier = Modifier.size(46.dp)
            )
        }

        Spacer(Modifier.height(22.dp))
        Text("خاویار واکی", fontSize = 31.sp, fontWeight = FontWeight.ExtraBold, color = TextMain)
        Spacer(Modifier.height(8.dp))
        Text(
            "بی‌سیم محلی؛ فقط با اطرافیانِ همین وای‌فای",
            fontSize = 13.sp,
            color = TextDim,
            textAlign = TextAlign.Center
        )

        Spacer(Modifier.height(36.dp))

        OutlinedTextField(
            value = name,
            onValueChange = onName,
            modifier = Modifier.fillMaxWidth(),
            label = { Text("نام کاربری") },
            placeholder = { Text("مثلاً پارسا") },
            leadingIcon = { Icon(Icons.Rounded.Person, contentDescription = null) },
            singleLine = true,
            shape = RoundedCornerShape(18.dp),
            colors = fieldColors()
        )

        Spacer(Modifier.height(16.dp))

        Button(
            onClick = onJoin,
            enabled = name.trim().length >= 2,
            modifier = Modifier
                .fillMaxWidth()
                .height(56.dp),
            shape = RoundedCornerShape(18.dp),
            colors = ButtonDefaults.buttonColors(
                containerColor = Accent,
                contentColor = Color(0xFF04211E),
                disabledContainerColor = AccentSoft.copy(alpha = 0.4f),
                disabledContentColor = TextDim
            )
        ) {
            Text("ورود به کانال", fontSize = 16.sp, fontWeight = FontWeight.Bold)
        }

        Spacer(Modifier.height(14.dp))

        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(
                if (wifi) Icons.Rounded.Wifi else Icons.Rounded.WifiOff,
                contentDescription = null,
                tint = if (wifi) Accent else Coral,
                modifier = Modifier.size(16.dp)
            )
            Spacer(Modifier.width(6.dp))
            Text(
                if (wifi) "به وای‌فای وصل هستی" else "برای دیدن اطرافیان، وای‌فای را روشن کن",
                fontSize = 12.sp,
                color = TextDim
            )
        }

        if (status.isNotBlank()) {
            Spacer(Modifier.height(12.dp))
            Text(status, fontSize = 12.sp, color = Coral, textAlign = TextAlign.Center)
        }

        if (!micGranted) {
            Spacer(Modifier.height(10.dp))
            TextButton(onClick = onRequestMic) {
                Text("اجازهٔ میکروفون", color = Accent, fontSize = 13.sp)
            }
        }

        Spacer(Modifier.height(26.dp))
        Text(
            "رمز عبور لازم نیست؛ نام تو فقط برای دستگاه‌های همین شبکه نمایش داده می‌شود.",
            fontSize = 11.sp,
            color = TextDim.copy(alpha = 0.8f),
            textAlign = TextAlign.Center
        )
        Spacer(Modifier.height(6.dp))
        TextButton(onClick = onAbout) {
            Icon(Icons.Rounded.Info, contentDescription = null, tint = Accent, modifier = Modifier.size(16.dp))
            Spacer(Modifier.width(6.dp))
            Text("درباره ما", color = Accent, fontSize = 13.sp)
        }
    }
}

// ---------------------------------------------------------------- main screen

@Composable
private fun WalkieScreen(
    username: String,
    peers: List<NearPeer>,
    speaking: Set<String>,
    transmitting: Boolean,
    busy: Boolean,
    amplitude: Float,
    wifi: Boolean,
    status: String,
    micGranted: Boolean,
    unread: Int,
    onChat: () -> Unit,
    onTalkStart: () -> Boolean,
    onTalkStop: () -> Unit,
    onRequestMic: () -> Unit,
    onProfile: () -> Unit,
    onAbout: () -> Unit
) {
    Column(
        Modifier
            .fillMaxSize()
            .statusBarsPadding()
            .navigationBarsPadding()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp, vertical = 14.dp)
    ) {
        TopBar(peers = peers, wifi = wifi, unread = unread, onChat = onChat)

        Spacer(Modifier.height(18.dp))
        NearbyCard(peers = peers, speaking = speaking, wifi = wifi)

        if (!micGranted) {
            Spacer(Modifier.height(14.dp))
            MicPermissionCard(onRequestMic)
        }

        Spacer(Modifier.height(6.dp))

        TalkButton(
            transmitting = transmitting,
            busy = busy,
            onStart = onTalkStart,
            onStop = onTalkStop
        )

        if (transmitting) {
            LinearProgressIndicator(
                progress = { amplitude },
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 30.dp)
                    .height(5.dp)
                    .clip(RoundedCornerShape(50)),
                color = Coral,
                trackColor = AccentSoft.copy(alpha = 0.4f)
            )
        }

        Spacer(Modifier.height(10.dp))

        val speaker = speaking.firstOrNull()
        Text(
            when {
                transmitting -> "صدای تو روی کانال پخش می‌شود…"
                busy && speaker != null -> "«$speaker» در حال صحبت است…"
                !wifi -> "برای پیدا کردن اطرافیان به وای‌فای وصل شو."
                else -> "دکمه را نگه دار و حرف بزن؛ رها کن تا ارسال شود."
            },
            modifier = Modifier.fillMaxWidth(),
            fontSize = 13.sp,
            color = when {
                transmitting -> Coral
                busy -> Accent
                else -> TextDim
            },
            textAlign = TextAlign.Center
        )

        if (status.isNotBlank()) {
            Spacer(Modifier.height(8.dp))
            Text(
                status,
                modifier = Modifier.fillMaxWidth(),
                fontSize = 12.sp,
                color = Accent,
                textAlign = TextAlign.Center
            )
        }

        Spacer(Modifier.height(20.dp))

        ProfileBar(username = username, onProfile = onProfile)

        Spacer(Modifier.height(10.dp))
        Text(
            "همهٔ افراد این کانال صدای تو را می‌شنوند.",
            modifier = Modifier.fillMaxWidth(),
            fontSize = 10.5.sp,
            color = TextDim.copy(alpha = 0.65f),
            textAlign = TextAlign.Center
        )
        Spacer(Modifier.height(2.dp))
        TextButton(onClick = onAbout) {
            Icon(Icons.Rounded.Info, contentDescription = null, tint = TextDim, modifier = Modifier.size(15.dp))
            Spacer(Modifier.width(5.dp))
            Text("درباره ما • نسخهٔ $APP_VERSION", color = TextDim, fontSize = 11.sp)
        }
        Spacer(Modifier.height(6.dp))
    }
}

@Composable
private fun TopBar(
    peers: List<NearPeer>,
    wifi: Boolean,
    unread: Int,
    onChat: () -> Unit
) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Box(
            Modifier
                .size(46.dp)
                .clip(CircleShape)
                .background(Brush.linearGradient(listOf(Accent, AccentDeep))),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                Icons.Rounded.Mic,
                contentDescription = null,
                tint = Color(0xFF04211E),
                modifier = Modifier.size(23.dp)
            )
        }
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text("خاویار واکی", fontSize = 20.sp, fontWeight = FontWeight.ExtraBold, color = TextMain)
            Text(
                if (peers.isEmpty()) "کانال محلی • در انتظار اطرافیان"
                else "کانال محلی • ${peers.size} نفر اطراف",
                fontSize = 11.5.sp,
                color = TextDim
            )
        }
        StatusPill(wifi)
        Spacer(Modifier.width(8.dp))
        ChatButton(unread = unread, onClick = onChat)
    }
}

@Composable
private fun ChatButton(unread: Int, onClick: () -> Unit) {
    Box(contentAlignment = Alignment.Center) {
        IconButton(
            onClick = onClick,
            modifier = Modifier
                .size(42.dp)
                .clip(CircleShape)
                .background(CardBg.copy(alpha = 0.95f))
                .border(1.dp, Color.White.copy(alpha = 0.06f), CircleShape)
        ) {
            Icon(
                Icons.Rounded.ChatBubble,
                contentDescription = "پیام‌های نزدیک",
                tint = Accent,
                modifier = Modifier.size(20.dp)
            )
        }
        if (unread > 0) {
            Box(
                Modifier
                    .align(Alignment.TopEnd)
                    .size(18.dp)
                    .clip(CircleShape)
                    .background(Coral),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    if (unread > 9) "۹+" else unread.toString(),
                    color = Color.White,
                    fontSize = 9.sp,
                    fontWeight = FontWeight.Bold
                )
            }
        }
    }
}

@Composable
private fun StatusPill(wifi: Boolean) {
    Row(
        Modifier
            .clip(RoundedCornerShape(50))
            .background(if (wifi) Accent.copy(alpha = 0.12f) else Coral.copy(alpha = 0.12f))
            .padding(horizontal = 11.dp, vertical = 7.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(
            if (wifi) Icons.Rounded.Wifi else Icons.Rounded.WifiOff,
            contentDescription = null,
            tint = if (wifi) Accent else Coral,
            modifier = Modifier.size(15.dp)
        )
        Spacer(Modifier.width(5.dp))
        Text(
            if (wifi) "آنلاین" else "آفلاین",
            fontSize = 11.sp,
            color = if (wifi) Accent else Coral,
            fontWeight = FontWeight.SemiBold
        )
    }
}

@Composable
private fun NearbyCard(peers: List<NearPeer>, speaking: Set<String>, wifi: Boolean) {
    Column(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(26.dp))
            .background(CardBg)
            .border(1.dp, Color.White.copy(alpha = 0.06f), RoundedCornerShape(26.dp))
            .padding(16.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Rounded.Groups, contentDescription = null, tint = Accent, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(6.dp))
            Text("نزدیک تو", fontSize = 15.sp, fontWeight = FontWeight.Bold, color = TextMain)
            Spacer(Modifier.width(8.dp))
            Box(
                Modifier
                    .clip(RoundedCornerShape(50))
                    .background(AccentSoft.copy(alpha = 0.45f))
                    .padding(horizontal = 8.dp, vertical = 2.dp)
            ) {
                Text("${peers.size} نفر", fontSize = 10.sp, color = Accent)
            }
            Spacer(Modifier.weight(1f))
            Text("همین وای‌فای", fontSize = 10.5.sp, color = TextDim)
        }

        Spacer(Modifier.height(14.dp))

        when {
            !wifi -> HintRow("وای‌فای روشن نیست؛ برای دیدن اطرافیان وصل شو.", Coral)
            peers.isEmpty() -> SearchingRow()
            else -> LazyRow(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                items(peers, key = { it.id }) { peer ->
                    PeerChip(peer = peer, speaking = peer.name in speaking)
                }
            }
        }
    }
}

@Composable
private fun HintRow(text: String, color: Color) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Icon(Icons.Rounded.WifiOff, contentDescription = null, tint = color, modifier = Modifier.size(16.dp))
        Spacer(Modifier.width(8.dp))
        Text(text, fontSize = 12.sp, color = TextDim)
    }
}

@Composable
private fun SearchingRow() {
    val transition = rememberInfiniteTransition(label = "search")
    val pulse by transition.animateFloat(
        initialValue = 0.35f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(850), RepeatMode.Reverse),
        label = "searchPulse"
    )
    Row(verticalAlignment = Alignment.CenterVertically) {
        Icon(
            Icons.Rounded.Wifi,
            contentDescription = null,
            tint = Accent.copy(alpha = pulse),
            modifier = Modifier.size(18.dp)
        )
        Spacer(Modifier.width(8.dp))
        Text(
            "در حال جست‌وجو… مطمئن شو بقیه هم روی همین وای‌فای هستند.",
            fontSize = 12.sp,
            color = TextDim
        )
    }
}

@Composable
private fun PeerChip(peer: NearPeer, speaking: Boolean) {
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = Modifier.widthIn(min = 64.dp, max = 84.dp)
    ) {
        Box(Modifier.size(64.dp), contentAlignment = Alignment.Center) {
            if (speaking) {
                val transition = rememberInfiniteTransition(label = "peer-speak")
                val pulse by transition.animateFloat(
                    initialValue = 0f,
                    targetValue = 1f,
                    animationSpec = infiniteRepeatable(tween(1100, easing = LinearEasing), RepeatMode.Restart),
                    label = "peerPulse"
                )
                Canvas(Modifier.size(64.dp)) {
                    drawCircle(
                        color = Accent.copy(alpha = (1f - pulse) * 0.4f),
                        radius = size.minDimension / 2f * (0.72f + 0.28f * pulse)
                    )
                }
            }
            Box(
                Modifier
                    .size(52.dp)
                    .clip(CircleShape)
                    .background(Brush.linearGradient(listOf(AccentSoft, Color(0xFF14504B))))
                    .border(
                        width = if (speaking) 2.dp else 1.dp,
                        color = if (speaking) Accent else Color.White.copy(alpha = 0.08f),
                        shape = CircleShape
                    ),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    peer.name.take(1),
                    color = Accent,
                    fontSize = 21.sp,
                    fontWeight = FontWeight.Bold
                )
            }
            Box(
                Modifier
                    .align(Alignment.BottomEnd)
                    .padding(end = 4.dp, bottom = 4.dp)
                    .size(13.dp)
                    .clip(CircleShape)
                    .background(if (speaking) Accent else Color(0xFF3BE08F))
                    .border(2.dp, CardBg, CircleShape)
            )
        }
        Spacer(Modifier.height(4.dp))
        Text(
            peer.name,
            fontSize = 12.sp,
            color = TextMain,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
        Text(
            if (speaking) "در حال صحبت" else "آنلاین",
            fontSize = 9.5.sp,
            color = if (speaking) Accent else TextDim,
            maxLines = 1
        )
    }
}

@Composable
private fun MicPermissionCard(onRequestMic: () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(18.dp))
            .background(Color(0xFF37231A))
            .border(1.dp, Coral.copy(alpha = 0.3f), RoundedCornerShape(18.dp))
            .clickable(onClick = onRequestMic)
            .padding(14.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(Icons.Rounded.Mic, contentDescription = null, tint = Color(0xFFFFB27A), modifier = Modifier.size(22.dp))
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text("اجازهٔ میکروفون لازم است", fontSize = 13.sp, fontWeight = FontWeight.Bold, color = Color(0xFFFFD9BE))
            Text("برای صحبت، دسترسی میکروفون را بده.", fontSize = 11.sp, color = TextDim)
        }
        Text("اجازه", fontSize = 11.sp, color = Coral, fontWeight = FontWeight.Bold)
    }
}

@Composable
private fun TalkButton(
    transmitting: Boolean,
    busy: Boolean,
    onStart: () -> Boolean,
    onStop: () -> Unit
) {
    val haptics = LocalHapticFeedback.current
    val startState by rememberUpdatedState(onStart)
    val stopState by rememberUpdatedState(onStop)
    val busyState by rememberUpdatedState(busy)

    val scale by animateFloatAsState(
        targetValue = if (transmitting) 1.05f else 1f,
        animationSpec = tween(160),
        label = "talkScale"
    )
    val transition = rememberInfiniteTransition(label = "rings")
    val pulse by transition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(1500, easing = LinearEasing), RepeatMode.Restart),
        label = "ringPulse"
    )

    Box(
        Modifier
            .fillMaxWidth()
            .height(300.dp),
        contentAlignment = Alignment.Center
    ) {
        if (transmitting) {
            Canvas(Modifier.size(310.dp)) {
                val radius = size.minDimension / 2f
                drawCircle(
                    color = Coral.copy(alpha = (1f - pulse) * 0.40f),
                    radius = radius * (0.62f + 0.38f * pulse)
                )
                val second = (pulse + 0.5f) % 1f
                drawCircle(
                    color = Coral.copy(alpha = (1f - second) * 0.25f),
                    radius = radius * (0.62f + 0.38f * second)
                )
            }
        }

        Box(
            Modifier
                .size(214.dp)
                .graphicsLayer {
                    scaleX = scale
                    scaleY = scale
                }
                .shadow(30.dp, CircleShape)
                .clip(CircleShape)
                .background(
                    Brush.radialGradient(
                        if (transmitting) listOf(Color(0xFFFF9C8E), Color(0xFFD63A2A))
                        else if (busy) listOf(Color(0xFF3E6B66), Color(0xFF20443F))
                        else listOf(Color(0xFF5BF3DD), Color(0xFF0E8F80))
                    )
                )
                .pointerInput(Unit) {
                    detectTapGestures(
                        onPress = {
                            if (!busyState) {
                                val started = startState()
                                if (started) {
                                    haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                                    try {
                                        tryAwaitRelease()
                                    } finally {
                                        stopState()
                                    }
                                }
                            }
                        }
                    )
                },
            contentAlignment = Alignment.Center
        ) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Icon(
                    Icons.Rounded.Mic,
                    contentDescription = if (transmitting) "در حال ارسال" else "نگه دار و صحبت کن",
                    tint = if (transmitting) Color.White else if (busy) TextDim else Color(0xFF04211E),
                    modifier = Modifier.size(54.dp)
                )
                Spacer(Modifier.height(6.dp))
                Text(
                    if (transmitting) "در حال ارسال" else "نگه دار",
                    fontSize = 16.sp,
                    fontWeight = FontWeight.Bold,
                    color = if (transmitting) Color.White else if (busy) TextDim else Color(0xFF04211E)
                )
            }
        }
    }
}

@Composable
private fun ChatScreen(
    peers: List<NearPeer>,
    messages: List<NearMessage>,
    status: String,
    onBack: () -> Unit,
    onSend: (String) -> Boolean
) {
    var draft by remember { mutableStateOf("") }
    val listState = rememberLazyListState()

    val submit = {
        val clean = draft.trim()
        if (clean.isNotEmpty() && onSend(clean)) draft = ""
    }

    LaunchedEffect(messages.size) {
        if (messages.isNotEmpty()) listState.animateScrollToItem(messages.lastIndex)
    }

    Column(
        Modifier
            .fillMaxSize()
            .statusBarsPadding()
            .navigationBarsPadding()
            .imePadding()
    ) {
        Row(
            Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(onClick = onBack) {
                Icon(
                    Icons.AutoMirrored.Rounded.ArrowBack,
                    contentDescription = "بازگشت",
                    tint = TextMain
                )
            }
            Column(Modifier.weight(1f)) {
                Text("پیام‌های نزدیک", fontSize = 17.sp, fontWeight = FontWeight.Bold, color = TextMain)
                Text(
                    if (peers.isEmpty()) "در انتظار اطرافیان روی وای‌فای"
                    else "${peers.size} نفر روی همین وای‌فای",
                    fontSize = 11.sp,
                    color = TextDim
                )
            }
        }

        LazyColumn(
            state = listState,
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth(),
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            if (messages.isEmpty()) {
                item {
                    Column(
                        Modifier
                            .fillMaxWidth()
                            .height(260.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.Center
                    ) {
                        Icon(
                            Icons.Rounded.ChatBubble,
                            contentDescription = null,
                            tint = AccentSoft,
                            modifier = Modifier.size(56.dp)
                        )
                        Spacer(Modifier.height(12.dp))
                        Text(
                            "هنوز پیامی رد و بدل نشده",
                            color = TextMain,
                            fontWeight = FontWeight.SemiBold,
                            fontSize = 14.sp
                        )
                        Spacer(Modifier.height(4.dp))
                        Text(
                            "اولین پیام این کانال را بفرست.",
                            color = TextDim,
                            fontSize = 12.sp
                        )
                    }
                }
            } else {
                items(messages, key = { it.id }) { message ->
                    MessageBubble(message)
                }
            }
        }

        if (status.isNotBlank()) {
            Text(
                status,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp),
                color = Coral,
                fontSize = 11.sp,
                textAlign = TextAlign.Center
            )
        }

        Row(
            Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            OutlinedTextField(
                value = draft,
                onValueChange = { draft = it.take(500) },
                modifier = Modifier.weight(1f),
                placeholder = { Text("پیام بنویس…") },
                shape = RoundedCornerShape(22.dp),
                maxLines = 4,
                colors = fieldColors(),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                keyboardActions = KeyboardActions(onSend = { submit() })
            )
            Spacer(Modifier.width(8.dp))
            Box(
                Modifier
                    .size(48.dp)
                    .clip(CircleShape)
                    .background(if (draft.isBlank()) AccentSoft.copy(alpha = 0.5f) else Accent)
                    .clickable(enabled = draft.isNotBlank(), onClick = submit),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    Icons.Rounded.Send,
                    contentDescription = "ارسال پیام",
                    tint = if (draft.isBlank()) TextDim else Color(0xFF04211E),
                    modifier = Modifier.size(22.dp)
                )
            }
        }
    }
}

@Composable
private fun MessageBubble(message: NearMessage) {
    val time = remember(message.timestamp) {
        SimpleDateFormat("HH:mm", Locale.getDefault()).format(Date(message.timestamp))
    }
    val nameColor = remember(message.from) { colorForName(message.from) }

    Row(
        Modifier.fillMaxWidth(),
        horizontalArrangement = if (message.mine) Arrangement.End else Arrangement.Start
    ) {
        Column(
            modifier = Modifier.widthIn(max = 300.dp),
            horizontalAlignment = if (message.mine) Alignment.End else Alignment.Start
        ) {
            if (!message.mine) {
                Text(
                    message.from,
                    color = nameColor,
                    fontSize = 10.5.sp,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.padding(start = 6.dp, bottom = 2.dp)
                )
            }
            Surface(
                color = if (message.mine) Accent else CardBg,
                shape = RoundedCornerShape(18.dp),
                border = if (message.mine) null else BorderStroke(1.dp, Color.White.copy(alpha = 0.06f))
            ) {
                Column(Modifier.padding(horizontal = 12.dp, vertical = 8.dp)) {
                    Text(
                        message.text,
                        color = if (message.mine) Color(0xFF04211E) else TextMain,
                        fontSize = 13.sp
                    )
                    Spacer(Modifier.height(2.dp))
                    Text(
                        time,
                        color = if (message.mine) Color(0xFF04211E).copy(alpha = 0.55f)
                        else TextDim.copy(alpha = 0.7f),
                        fontSize = 9.sp,
                        modifier = Modifier.align(Alignment.End)
                    )
                }
            }
        }
    }
}

private val namePalette = listOf(
    Accent,
    Color(0xFFFFB27A),
    Color(0xFF8AB4FF),
    Color(0xFFD79BFF),
    Color(0xFF7FE38F)
)

private fun colorForName(name: String): Color =
    namePalette[(name.hashCode() and Int.MAX_VALUE) % namePalette.size]

@Composable
private fun ProfileBar(username: String, onProfile: () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(20.dp))
            .background(CardBg.copy(alpha = 0.9f))
            .border(1.dp, Color.White.copy(alpha = 0.05f), RoundedCornerShape(20.dp))
            .clickable(onClick = onProfile)
            .padding(12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            Modifier
                .size(38.dp)
                .clip(CircleShape)
                .background(AccentSoft.copy(alpha = 0.45f)),
            contentAlignment = Alignment.Center
        ) {
            Text(username.take(1), color = Accent, fontWeight = FontWeight.Bold, fontSize = 16.sp)
        }
        Spacer(Modifier.width(11.dp))
        Column(Modifier.weight(1f)) {
            Text(username, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = TextMain)
            Text("پروفایل و تنظیمات کانال", fontSize = 10.5.sp, color = TextDim)
        }
        Icon(Icons.Rounded.Settings, contentDescription = "تنظیمات", tint = TextDim, modifier = Modifier.size(20.dp))
    }
}

@Composable
private fun ProfileDialog(
    username: String,
    onDismiss: () -> Unit,
    onAbout: () -> Unit,
    onSave: (String) -> Unit,
    onLeave: () -> Unit
) {
    var name by remember { mutableStateOf(username) }
    val clean = name.trim().replace("|", " ").take(20)

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = CardBg,
        titleContentColor = TextMain,
        textContentColor = TextDim,
        title = { Text("پروفایل", fontWeight = FontWeight.Bold) },
        text = {
            Column {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it.take(20) },
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text("نام کاربری") },
                    leadingIcon = { Icon(Icons.Rounded.Person, contentDescription = null) },
                    singleLine = true,
                    shape = RoundedCornerShape(16.dp),
                    colors = fieldColors()
                )
                Spacer(Modifier.height(10.dp))
                Text(
                    "این نام فقط برای دستگاه‌های روی همین وای‌فای دیده می‌شود.",
                    fontSize = 11.sp,
                    color = TextDim
                )
                Spacer(Modifier.height(10.dp))
                TextButton(onClick = onAbout, modifier = Modifier.fillMaxWidth()) {
                    Icon(Icons.Rounded.Info, contentDescription = null, tint = Accent, modifier = Modifier.size(17.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("درباره ما", color = Accent, fontSize = 13.sp)
                }
                Spacer(Modifier.height(2.dp))
                TextButton(onClick = onLeave, modifier = Modifier.fillMaxWidth()) {
                    Icon(Icons.Rounded.Logout, contentDescription = null, tint = Coral, modifier = Modifier.size(17.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("خروج از کانال", color = Coral, fontSize = 13.sp)
                }
            }
        },
        confirmButton = {
            TextButton(onClick = { onSave(clean) }, enabled = clean.length >= 2) {
                Text("ذخیره", color = Accent, fontWeight = FontWeight.Bold)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("بستن", color = TextDim) }
        }
    )
}

@Composable
private fun AboutDialog(onDismiss: () -> Unit) {
    val context = LocalContext.current
    val clipboard = LocalClipboardManager.current

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = CardBg,
        titleContentColor = TextMain,
        textContentColor = TextDim,
        title = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    Modifier
                        .size(38.dp)
                        .clip(CircleShape)
                        .background(Brush.linearGradient(listOf(Accent, AccentDeep))),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        Icons.Rounded.Mic,
                        contentDescription = null,
                        tint = Color(0xFF04211E),
                        modifier = Modifier.size(20.dp)
                    )
                }
                Spacer(Modifier.width(10.dp))
                Column {
                    Text("درباره ما", fontWeight = FontWeight.Bold)
                    Text(
                        "خاویار واکی • نسخهٔ $APP_VERSION",
                        fontSize = 11.sp,
                        color = TextDim,
                        fontWeight = FontWeight.Normal
                    )
                }
            }
        },
        text = {
            Column {
                Text(
                    "«خاویار واکی» یک بی‌سیم و پیام‌رسان محلی روی وای‌فای است؛ بدون سرور، بدون اینترنت و بدون ثبت‌نام. با آن می‌توانی با اطرافیان روی همین شبکه صحبت کنی، پیام بفرستی و تماس گروهی بسازی و خودت انتخاب کنی چه کسانی در تماس باشند.",
                    fontSize = 12.5.sp,
                    color = TextMain,
                    lineHeight = 20.sp
                )
                Spacer(Modifier.height(14.dp))
                Column(
                    Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(16.dp))
                        .background(Color(0xFF0B2825))
                        .padding(12.dp)
                ) {
                    Text("برنامه‌نویس", fontSize = 10.5.sp, color = TextDim)
                    Spacer(Modifier.height(2.dp))
                    Text("ایمیل برنامه‌نویس", fontSize = 13.sp, color = TextMain, fontWeight = FontWeight.SemiBold)
                    Spacer(Modifier.height(7.dp))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            Icons.Rounded.Email,
                            contentDescription = null,
                            tint = Accent,
                            modifier = Modifier.size(17.dp)
                        )
                        Spacer(Modifier.width(6.dp))
                        Text(
                            DEVELOPER_EMAIL,
                            color = Accent,
                            fontSize = 12.5.sp,
                            fontWeight = FontWeight.SemiBold,
                            textDecoration = TextDecoration.Underline,
                            modifier = Modifier.clickable { openEmailComposer(context, DEVELOPER_EMAIL) }
                        )
                    }
                    Spacer(Modifier.height(8.dp))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        TextButton(
                            onClick = {
                                clipboard.setText(AnnotatedString(DEVELOPER_EMAIL))
                                Toast.makeText(context, "ایمیل برنامه‌نویس کپی شد.", Toast.LENGTH_SHORT).show()
                            },
                            contentPadding = PaddingValues(horizontal = 0.dp, vertical = 0.dp)
                        ) {
                            Icon(
                                Icons.Rounded.ContentCopy,
                                contentDescription = null,
                                tint = Accent,
                                modifier = Modifier.size(15.dp)
                            )
                            Spacer(Modifier.width(5.dp))
                            Text("کپی ایمیل", color = Accent, fontSize = 12.sp)
                        }
                        Spacer(Modifier.width(16.dp))
                        TextButton(
                            onClick = { openEmailComposer(context, DEVELOPER_EMAIL) },
                            contentPadding = PaddingValues(horizontal = 0.dp, vertical = 0.dp)
                        ) {
                            Icon(
                                Icons.Rounded.Send,
                                contentDescription = null,
                                tint = Accent,
                                modifier = Modifier.size(15.dp)
                            )
                            Spacer(Modifier.width(5.dp))
                            Text("ارسال ایمیل", color = Accent, fontSize = 12.sp)
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) {
                Text("بستن", color = Accent, fontWeight = FontWeight.Bold)
            }
        }
    )
}

private fun openEmailComposer(context: android.content.Context, email: String) {
    try {
        val intent = Intent(Intent.ACTION_SENDTO, Uri.parse("mailto:$email"))
        context.startActivity(intent)
    } catch (_: Exception) {
        Toast.makeText(context, "برنامهٔ ایمیل روی این گوشی پیدا نشد.", Toast.LENGTH_SHORT).show()
    }
}

@Composable
private fun fieldColors() = OutlinedTextFieldDefaults.colors(
    focusedTextColor = TextMain,
    unfocusedTextColor = TextMain,
    focusedContainerColor = Color(0xFF0B2825),
    unfocusedContainerColor = Color(0xFF0B2825),
    cursorColor = Accent,
    focusedBorderColor = Accent,
    unfocusedBorderColor = Color.White.copy(alpha = 0.12f),
    focusedLabelColor = Accent,
    unfocusedLabelColor = TextDim,
    focusedLeadingIconColor = Accent,
    unfocusedLeadingIconColor = TextDim,
    focusedPlaceholderColor = TextDim.copy(alpha = 0.6f),
    unfocusedPlaceholderColor = TextDim.copy(alpha = 0.6f)
)
