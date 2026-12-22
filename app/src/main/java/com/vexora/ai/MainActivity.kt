package com.vexora.ai

import android.Manifest
import android.app.Activity
import android.view.WindowManager
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Bundle
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.speech.RecognitionListener
import android.speech.tts.TextToSpeech
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.ArrowUpward
import androidx.compose.material.icons.filled.AttachFile
import androidx.compose.material.icons.filled.CameraAlt
import androidx.compose.material.icons.filled.ChatBubbleOutline
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.Menu
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.MoreHoriz
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Save
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Call
import androidx.compose.material.icons.filled.Videocam
import androidx.compose.material.icons.filled.VolumeUp
import androidx.compose.material.icons.filled.VolumeOff
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.Extension
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.filled.Wifi
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.StrokeCap
import androidx.core.content.ContextCompat
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.viewmodel.compose.viewModel
import coil.compose.AsyncImage
import coil.compose.AsyncImagePainter
import coil.compose.SubcomposeAsyncImage
import coil.compose.SubcomposeAsyncImageContent
import coil.request.ImageRequest
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.util.Locale
import android.util.Base64

private val Black = Color(0xFF09090B)
private val Surface1 = Color(0xFF141416)
private val Surface2 = Color(0xFF1E1F24)
private val Purple = Color(0xFF9B8AFB)
private val Blue = Color(0xFFB69CFF)
private val AppGradient = Brush.verticalGradient(listOf(Color(0xFF050506), Color(0xFF100B19), Color(0xFF070609)))
private val AccentGradient = Brush.horizontalGradient(listOf(Color(0xFF8C5BDB), Color(0xFFC4A5FF), Color(0xFF7040B5)))
private val Muted = Color(0xFF92929B)

class MainActivity : ComponentActivity() {
    private var oauthCallback by mutableStateOf<Uri?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        oauthCallback = intent?.data
        window.statusBarColor = android.graphics.Color.rgb(9,9,11)
        window.navigationBarColor = android.graphics.Color.rgb(9,9,11)
        setContent { VexoraTheme { VexoraApp(oauthCallback = oauthCallback) } }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        oauthCallback = intent.data
    }
}

@Composable
private fun VexoraTheme(content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = darkColorScheme(
        background = Black, surface = Surface1, surfaceVariant = Surface2,
        primary = Purple, secondary = Blue, tertiary = Blue, onPrimary = Black, onBackground = Color.White,
        onSurface = Color.White, onSurfaceVariant = Muted
    ), content = content)
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun VexoraApp(oauthCallback: Uri? = null, vm: ChatViewModel = viewModel()) {
    val state by vm.state.collectAsState()
    val context = LocalContext.current
    val activity = context as? Activity
    var splashVisible by remember { mutableStateOf(true) }
    LaunchedEffect(Unit) {
        activity?.window?.setFlags(WindowManager.LayoutParams.FLAG_FULLSCREEN, WindowManager.LayoutParams.FLAG_FULLSCREEN)
        delay(1500)
        splashVisible = false
        activity?.window?.clearFlags(WindowManager.LayoutParams.FLAG_FULLSCREEN)
    }
    val scope = rememberCoroutineScope()
    var draft by remember { mutableStateOf("") }
    var drawer by remember { mutableStateOf(false) }
    var sheet by remember { mutableStateOf("") }
    var dialog by remember { mutableStateOf("") }
    var rename by remember { mutableStateOf("") }
    var chatSearch by remember { mutableStateOf("") }
    var memoryKey by remember { mutableStateOf("") }
    var memoryValue by remember { mutableStateOf("") }
    var authEmail by remember { mutableStateOf("") }
    var authPassword by remember { mutableStateOf("") }
    var authCreateAccount by remember { mutableStateOf(false) }
    var profileCountryCode by remember { mutableStateOf(Locale.getDefault().country) }
    var selectedImage by remember { mutableStateOf<Uri?>(null) }
    var selectedFile by remember { mutableStateOf<Uri?>(null) }
    var selectedFileName by remember { mutableStateOf<String?>(null) }
    var selectedFileMime by remember { mutableStateOf<String?>(null) }
    var zoomImage by remember { mutableStateOf<String?>(null) }
    var menuMessage by remember { mutableStateOf<ChatMessage?>(null) }
    var editTarget by remember { mutableStateOf<ChatMessage?>(null) }
    var editDraft by remember { mutableStateOf("") }
    var status by remember { mutableStateOf("Checking backend…") }
    var menuExpanded by remember { mutableStateOf(false) }
    var speakerEnabled by remember { mutableStateOf(true) }
    var isListening by remember { mutableStateOf(false) }
    var voiceLevel by remember { mutableFloatStateOf(0.12f) }
    var callMode by remember { mutableStateOf("") }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri -> selectedImage = uri; selectedFile = null }
    val documentPicker = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        selectedFile = uri
        selectedImage = null
        selectedFileMime = uri?.let { context.contentResolver.getType(it) }
        selectedFileName = uri?.lastPathSegment?.substringAfterLast("/") ?: "document"
    }
    val camera = rememberLauncherForActivityResult(ActivityResultContracts.TakePicturePreview()) { bitmap ->
        if (bitmap != null) {
            val bytes = java.io.ByteArrayOutputStream().also { bitmap.compress(android.graphics.Bitmap.CompressFormat.JPEG, 82, it) }.toByteArray()
            val encoded = Base64.encodeToString(bytes, Base64.NO_WRAP)
            selectedImage = null
            vm.send(draft, encoded, null); draft = ""
        }
    }
    val speechRecognizer = remember(context) {
        if (SpeechRecognizer.isRecognitionAvailable(context)) SpeechRecognizer.createSpeechRecognizer(context) else null
    }
    val voiceIntent = remember {
        Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, Locale.getDefault())
        }
    }
    val micPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted && speechRecognizer != null) {
            isListening = true
            speechRecognizer.startListening(voiceIntent)
        } else status = "Microphone permission is required for voice input."
    }
    val startVoiceInput: () -> Unit = {
        if (speechRecognizer == null) status = "Speech recognition is unavailable on this device."
        else if (ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) {
            isListening = true
            voiceLevel = 0.18f
            speechRecognizer.startListening(voiceIntent)
        } else micPermission.launch(Manifest.permission.RECORD_AUDIO)
    }
    DisposableEffect(speechRecognizer) {
        speechRecognizer?.setRecognitionListener(object : RecognitionListener {
            override fun onReadyForSpeech(params: Bundle?) { isListening = true }
            override fun onBeginningOfSpeech() { isListening = true }
            override fun onRmsChanged(rmsdB: Float) { voiceLevel = ((rmsdB + 2f) / 14f).coerceIn(0.08f, 1f) }
            override fun onBufferReceived(buffer: ByteArray?) {}
            override fun onEndOfSpeech() { isListening = false; voiceLevel = 0.08f }
            override fun onError(error: Int) { isListening = false; voiceLevel = 0.08f }
            override fun onResults(results: Bundle?) {
                isListening = false
                voiceLevel = 0.08f
                val spoken = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull()?.trim()
                if (!spoken.isNullOrBlank()) { draft = ""; vm.send(spoken) }
            }
            override fun onPartialResults(partialResults: Bundle?) {
                val partial = partialResults?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull()
                if (!partial.isNullOrBlank()) draft = partial
            }
            override fun onEvent(eventType: Int, params: Bundle?) {}
        })
        onDispose { speechRecognizer?.cancel(); speechRecognizer?.destroy() }
    }
    var ttsReady by remember { mutableStateOf(false) }
    val tts = remember(context) {
        TextToSpeech(context) { result -> ttsReady = result == TextToSpeech.SUCCESS }
    }
    LaunchedEffect(ttsReady) {
        if (ttsReady) tts.language = Locale.getDefault()
    }
    DisposableEffect(tts) {
        onDispose { tts.stop(); tts.shutdown() }
    }
    LaunchedEffect(state.messages.lastOrNull()?.id, speakerEnabled, ttsReady) {
        val last = state.messages.lastOrNull()
        if (ttsReady && speakerEnabled && last?.role == "assistant" && last.text.isNotBlank()) {
            tts.speak(last.text, TextToSpeech.QUEUE_FLUSH, null, last.id)
        } else if (!speakerEnabled) tts.stop()
    }
    LaunchedEffect(Unit) { vm.checkBackend { status = it } }
    LaunchedEffect(oauthCallback) { oauthCallback?.let { vm.completeOAuthCallback(it) } }
    LaunchedEffect(state.isAuthenticated) {
        if (state.isAuthenticated && dialog == "auth") dialog = ""
    }
    val drawerState = rememberDrawerState(DrawerValue.Closed)
    Box(Modifier.fillMaxSize()) {
    ModalNavigationDrawer(
        drawerState = drawerState,
        drawerContent = {
            ModalDrawerSheet(drawerContainerColor = Color(0xFF100B16), modifier = Modifier.fillMaxHeight().width(320.dp)) {
                Column(Modifier.fillMaxSize().padding(18.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(Modifier.size(42.dp).clip(RoundedCornerShape(15.dp)).background(Purple.copy(alpha=.18f)), contentAlignment = Alignment.Center) {
                            Icon(Icons.Default.AutoAwesome, null, tint = Purple)
                        }
                        Spacer(Modifier.width(12.dp))
                        Text("Vexora", fontSize = 24.sp, fontWeight = FontWeight.Bold)
                    }
                    Spacer(Modifier.height(24.dp))
                    Text("WORKSPACE", color = Muted, fontSize = 10.sp, fontWeight = FontWeight.Bold)
                    Spacer(Modifier.height(10.dp))
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        DrawerFeatureCard("Profile", "Account & identity", Icons.Default.Person, Modifier.weight(1f)) { dialog = "profile"; scope.launch { drawerState.close() } }
                        DrawerFeatureCard("Apps & Plugins", "Extend Vexora", Icons.Default.Extension, Modifier.weight(1f)) { dialog = "plugins"; scope.launch { drawerState.close() } }
                    }
                    Spacer(Modifier.height(10.dp))
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        DrawerFeatureCard("New Chat", "Start fresh", Icons.Default.Add, Modifier.weight(1f)) { vm.newChat(); scope.launch { drawerState.close() } }
                        DrawerFeatureCard("Settings", "Preferences", Icons.Default.Settings, Modifier.weight(1f)) { dialog = "settings"; scope.launch { drawerState.close() } }
                    }
                    Spacer(Modifier.height(24.dp))
                    Text("CHAT HISTORY", color = Muted, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                    Spacer(Modifier.height(10.dp))
                    TextField(value = chatSearch, onValueChange = { chatSearch = it }, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp), placeholder = { Text("Search chats", color = Muted, fontSize = 13.sp) }, leadingIcon = { Icon(Icons.Default.Search, null, tint = Muted) }, singleLine = true, shape = RoundedCornerShape(14.dp), colors = TextFieldDefaults.colors(focusedContainerColor = Surface2, unfocusedContainerColor = Surface2, focusedIndicatorColor = Color.Transparent, unfocusedIndicatorColor = Color.Transparent))
                    Spacer(Modifier.height(10.dp))
                    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(13.dp)).background(Surface2).clickable { vm.newChat(); scope.launch { drawerState.close() } }.padding(13.dp), verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Default.ChatBubbleOutline, null, tint = Purple)
                        Spacer(Modifier.width(10.dp)); Text("New conversation")
                    }
                    Spacer(Modifier.height(12.dp))
                    if (state.sessions.isEmpty()) Text("No saved chats yet", color = Muted, fontSize = 13.sp)
                    state.sessions.filter { it.title.contains(chatSearch, ignoreCase = true) }.forEach { session ->
                        Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(if (session.id == state.sessionId) Surface2 else Color.Transparent).clickable { vm.openSession(session.id); scope.launch { drawerState.close() } }.padding(horizontal = 10.dp, vertical = 11.dp), verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Default.ChatBubbleOutline, null, tint = Muted, modifier = Modifier.size(17.dp))
                            Spacer(Modifier.width(9.dp))
                            Text(session.title, color = Color.White, fontSize = 13.sp, maxLines = 1, modifier = Modifier.weight(1f))
                        }
                    }
                    Spacer(Modifier.height(24.dp))
                    Text("SAVED MEMORIES", color = Muted, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                    Spacer(Modifier.height(8.dp))
                    if (state.memories.isEmpty()) Text("Your saved memories will appear here.", color = Muted, fontSize = 13.sp)
                    state.memories.forEach { m ->
                        Column(Modifier.fillMaxWidth().padding(vertical = 7.dp)) {
                            Text(m.key, color = Color.White, fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
                            Text(m.value, color = Muted, fontSize = 12.sp, maxLines = 2)
                        }
                    }
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        TextButton(onClick = { dialog = "profile"; scope.launch { drawerState.close() } }) {
                            Icon(Icons.Default.Person, null, tint = Purple)
                            Text("Profile", color = Color.White, fontSize = 11.sp)
                        }
                        TextButton(onClick = { dialog = "plugins"; scope.launch { drawerState.close() } }) {
                            Icon(Icons.Default.Extension, null, tint = Purple)
                            Text("Plugins", color = Color.White, fontSize = 11.sp)
                        }
                        TextButton(onClick = { dialog = "settings"; scope.launch { drawerState.close() } }) {
                            Icon(Icons.Default.Settings, null, tint = Purple)
                            Text("Settings", color = Color.White, fontSize = 11.sp)
                        }
                    }
                    Spacer(Modifier.weight(1f))
                    Text("Vexora AI • Personal assistant", color = Muted, fontSize = 12.sp)
                }
            }
        }
    ) {
        Scaffold(modifier = Modifier.background(AppGradient), containerColor = Color.Transparent, topBar = {
            Row(
                Modifier.fillMaxWidth().windowInsetsPadding(WindowInsets.statusBars).height(64.dp)
                    .background(Brush.horizontalGradient(listOf(Black, Color(0xFF211333), Color(0xFF100B18))))
                    .padding(horizontal = 12.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                CircleIcon(Icons.Default.Menu, "Open sidebar") { scope.launch { drawerState.open() } }
                Spacer(Modifier.width(8.dp))
                Column(Modifier.weight(1f)) {
                    
                }
                TextButton(onClick = { vm.newChat() }) { Icon(Icons.Default.Add, null, tint = Purple); Text("New chat", color = Color.White, fontSize = 12.sp) }
                Spacer(Modifier.width(2.dp))
                CircleIcon(Icons.Default.Lock, "Privacy and account") { dialog = "profile" }
                Spacer(Modifier.width(3.dp))
                Box {
                    CircleIcon(Icons.Default.MoreHoriz, "Open menu") { menuExpanded = true }
                    DropdownMenu(expanded = menuExpanded, onDismissRequest = { menuExpanded = false }, modifier = Modifier.background(Color(0xFF17111F))) {
                        DropdownMenuItem(text = { Text("Menu", fontWeight = FontWeight.Bold, color = Purple) }, onClick = {}, enabled = false)
                        DropdownMenuItem(text = { Text("New chat") }, leadingIcon = { Icon(Icons.Default.Add, null) }, onClick = { menuExpanded = false; vm.newChat() })
                        DropdownMenuItem(text = { Text("Attach image or file") }, leadingIcon = { Icon(Icons.Default.AttachFile, null) }, onClick = { menuExpanded = false; sheet = "attach" })
                        DropdownMenuItem(text = { Text("Voice input") }, leadingIcon = { Icon(Icons.Default.Mic, null) }, onClick = { menuExpanded = false; startVoiceInput() })
                        DropdownMenuItem(text = { Text(if (speakerEnabled) "Turn replies off" else "Turn replies on") }, leadingIcon = { Icon(if (speakerEnabled) Icons.Default.VolumeOff else Icons.Default.VolumeUp, null) }, onClick = { menuExpanded = false; speakerEnabled = !speakerEnabled; if (!speakerEnabled) tts.stop() })
                        DropdownMenuItem(text = { Text("Rename chat") }, leadingIcon = { Icon(Icons.Default.Edit, null) }, onClick = { menuExpanded = false; rename = state.currentTitle; dialog = "rename" })
                        DropdownMenuItem(text = { Text("Memory manager") }, leadingIcon = { Icon(Icons.Default.Save, null) }, onClick = { menuExpanded = false; vm.refreshMemories(); dialog = "memory" })
                        DropdownMenuItem(text = { Text("Backend status") }, leadingIcon = { Icon(Icons.Default.Wifi, null) }, onClick = { menuExpanded = false; vm.checkBackend { status = it }; dialog = "status" })
                        DropdownMenuItem(text = { Text(if (state.isAuthenticated) "Sign out" else "Sign in / Create account") }, leadingIcon = { Icon(Icons.Default.Person, null) }, onClick = { menuExpanded = false; if (state.isAuthenticated) vm.signOut() else dialog = "auth" })
                        DropdownMenuItem(text = { Text("Clear current chat") }, leadingIcon = { Icon(Icons.Default.Delete, null) }, onClick = { menuExpanded = false; vm.clearChat() })
                        DropdownMenuItem(text = { Text("Settings") }, leadingIcon = { Icon(Icons.Default.Settings, null) }, onClick = { menuExpanded = false; dialog = "settings" })
                    }
                }
            }
        }, bottomBar = {
            Column(Modifier.fillMaxWidth().background(Brush.verticalGradient(listOf(Color(0xFF09080D), Color(0xFF100B18))))) {
                if (callMode == "voice") {
                    Row(
                        Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 7.dp)
                            .clip(RoundedCornerShape(16.dp))
                            .background(Brush.horizontalGradient(listOf(Color(0xFF251637), Color(0xFF160F20))))
                            .padding(horizontal = 12.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text("Voice chat", color = Color.White, fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
                            Text(if (isListening) "Listening • pause to send" else "Tap mic and speak", color = Muted, fontSize = 10.sp)
                        }
                        VoiceWaveform(isListening, voiceLevel, Modifier.width(82.dp).height(28.dp))
                        IconButton(onClick = { if (isListening) speechRecognizer?.stopListening() else startVoiceInput() }) {
                            Icon(if (isListening) Icons.Default.Stop else Icons.Default.Mic, "Toggle microphone", tint = Purple)
                        }
                        IconButton(onClick = { speakerEnabled = !speakerEnabled; if (!speakerEnabled) tts.stop() }) {
                            Icon(if (speakerEnabled) Icons.Default.VolumeUp else Icons.Default.VolumeOff, "Speaker on or off", tint = if (speakerEnabled) Purple else Muted)
                        }
                        IconButton(onClick = { callMode = ""; speechRecognizer?.cancel(); isListening = false }) {
                            Icon(Icons.Default.Close, "End voice chat", tint = Color(0xFFFF8C9B))
                        }
                    }
                }
                if (selectedImage != null || selectedFile != null) {
                    Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text(if (selectedImage != null) "Image attached" else "File: ${selectedFileName ?: "document"}", color = Purple, modifier = Modifier.weight(1f))
                        IconButton(onClick = { selectedImage = null; selectedFile = null; selectedFileName = null; selectedFileMime = null }) { Icon(Icons.Default.Close, null, tint = Muted) }
                    }
                }
                Row(
                    Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp)
                        .clip(RoundedCornerShape(26.dp))
                        .background(Brush.horizontalGradient(listOf(Color(0xFF15111B), Color(0xFF29183D), Color(0xFF17101F))))
                        .padding(horizontal = 7.dp, vertical = 5.dp),
                    verticalAlignment = Alignment.Bottom
                ) {
                    TextField(value = draft, onValueChange = { draft = it }, modifier = Modifier.weight(1f),
                        placeholder = { Text(if (isListening) "Listening…" else "Message Vexora", color = Muted) }, maxLines = 5,
                        colors = TextFieldDefaults.colors(focusedContainerColor = Color.Transparent, unfocusedContainerColor = Color.Transparent, focusedIndicatorColor = Color.Transparent, unfocusedIndicatorColor = Color.Transparent, cursorColor = Purple))
                    IconButton(onClick = { speakerEnabled = !speakerEnabled; if (!speakerEnabled) tts.stop() }) {
                        Icon(if (speakerEnabled) Icons.Default.VolumeUp else Icons.Default.VolumeOff, "Automatic voice reply on or off", tint = if (speakerEnabled) Blue else Muted)
                    }
                    if (draft.isBlank() && selectedImage == null && selectedFile == null) {
                        IconButton(onClick = { if (isListening) speechRecognizer?.stopListening() else startVoiceInput() }) {
                            Icon(if (isListening) Icons.Default.Stop else Icons.Default.Mic, "Speak and auto-send after pause", tint = if (isListening) Purple else Purple)
                        }
                    } else {
                        IconButton(onClick = {
                            val uri = selectedImage
                            val encoded = uri?.let { u -> runCatching { context.contentResolver.openInputStream(u)?.use { Base64.encodeToString(it.readBytes(), Base64.NO_WRAP) } }.getOrNull() }
                            val fileUri = selectedFile
                            val encodedFile = fileUri?.let { u -> runCatching { context.contentResolver.openInputStream(u)?.use { Base64.encodeToString(it.readBytes(), Base64.NO_WRAP) } }.getOrNull() }
                            vm.send(draft, encoded, uri?.toString(), uri?.let { context.contentResolver.getType(it) } ?: "image/jpeg", selectedFileName, encodedFile, selectedFileMime)
                            draft = ""; selectedImage = null; selectedFile = null; selectedFileName = null; selectedFileMime = null
                        }, enabled = !state.sending) { Icon(Icons.Default.ArrowUpward, "Send", tint = Black, modifier = Modifier.clip(CircleShape).background(AccentGradient).padding(7.dp)) }
                    }
                }
                Text("Vexora can make mistakes. Check important information.", color = Muted, fontSize = 10.sp, modifier = Modifier.fillMaxWidth().padding(bottom = 5.dp), textAlign = TextAlign.Center)
            }
        }) { padding ->
            LazyColumn(Modifier.fillMaxSize().padding(padding).padding(horizontal = 16.dp), reverseLayout = false, contentPadding = PaddingValues(top = 14.dp, bottom = 12.dp), verticalArrangement = Arrangement.spacedBy(18.dp)) {
                if (state.messages.isEmpty()) item {
                    Column(Modifier.fillMaxWidth().padding(top = 100.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                        Box(Modifier.size(58.dp).clip(RoundedCornerShape(20.dp)).background(Brush.linearGradient(listOf(Purple.copy(alpha=.22f), Purple.copy(alpha=.14f)))), contentAlignment = Alignment.Center) { Icon(Icons.Default.AutoAwesome, null, tint = Purple, modifier = Modifier.size(28.dp)) }
                        Spacer(Modifier.height(18.dp)); Text("How can I help?", fontSize = 25.sp, fontWeight = FontWeight.SemiBold)
                        Text("Ask anything. I'm Vexora.", color = Muted, modifier = Modifier.padding(top = 7.dp))
                    }
                }
                items(state.messages, key = { it.id }) { msg ->
                    MessageItem(msg, onImage = { zoomImage = it }, onLongPress = {
                        if (msg.role == "user") {
                            editTarget = msg
                            editDraft = msg.text
                        } else {
                            menuMessage = msg
                        }
                    })
                }
                if (state.sending) item {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Default.AutoAwesome, null, tint = Purple, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(9.dp)); Text("Vexora is thinking…", color = Muted, fontSize = 14.sp)
                    }
                }
                if (state.online == false) item { Text("Offline • Check your internet connection", color = Color(0xFFFFA6A6), fontSize = 12.sp, modifier = Modifier.fillMaxWidth().padding(vertical = 5.dp)) }
                state.error?.let { error ->
                    item {
                        Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(Surface1).padding(14.dp)) {
                            Text(error, color = Color(0xFFFFA6A6), fontSize = 13.sp)
                            TextButton(onClick = { vm.retryLast() }) { Icon(Icons.Default.Refresh, null); Text("Retry") }
                        }
                    }
                }
            }
        }
    }
        if (splashVisible) VexoraSplashScreen()
    }

    if (sheet.isNotEmpty()) {
        ModalBottomSheet(onDismissRequest = { sheet = "" }, containerColor = Surface1, contentColor = Color.White) {
            when (sheet) {
                "attach" -> {
                    SheetAction("Camera", Icons.Default.CameraAlt) { sheet = ""; camera.launch(null) }
                    SheetAction("Gallery / Photos", Icons.Default.Add) { sheet = ""; picker.launch("image/*") }
                    SheetAction("PDF / Files", Icons.Default.FolderOpen) { sheet = ""; documentPicker.launch("*/*") }
                    SheetAction("Memory", Icons.Default.Save) { sheet = ""; dialog = "memory" }
                    SheetAction("Apps & Plugins", Icons.Default.Extension) { sheet = ""; dialog = "plugins" }
                }
            }
            Spacer(Modifier.height(28.dp))
        }
    }
    if (dialog.isNotEmpty()) {
        AlertDialog(onDismissRequest = { dialog = "" }, containerColor = Color(0xFF15101D), titleContentColor = Color.White, textContentColor = Muted,
            title = { Text(when(dialog) { "rename" -> "Rename chat"; "memory" -> "Memory manager"; "status" -> "Backend status"; "auth" -> if (authCreateAccount) "Create Vexora account" else "Sign in to Vexora"; "profile" -> "Profile"; "owner" -> "Owner device approvals"; "plugins" -> "Plugins"; else -> "Settings" }) },
            text = {
                Column {
                    when(dialog) {
                        "rename" -> OutlinedTextField(rename, { rename = it }, label = { Text("Chat name") })
                        "memory" -> {
                            OutlinedTextField(memoryKey, { memoryKey = it }, label = { Text("Memory key") })
                            Spacer(Modifier.height(8.dp))
                            OutlinedTextField(memoryValue, { memoryValue = it }, label = { Text("Memory value") })
                            Spacer(Modifier.height(10.dp))
                            Text("Saved memories: ${state.memories.size}", color = Muted)
                            Column(Modifier.heightIn(max = 260.dp).verticalScroll(rememberScrollState())) {
                                state.memories.forEach { Text("• ${it.key}: ${it.value}", color = Muted, fontSize = 12.sp, modifier = Modifier.padding(vertical = 3.dp)) }
                            }
                        }
                        "status" -> Text(status)
                        "profile" -> Column {
                            Text(if (state.isAuthenticated) "You are signed in. Your chats and memories sync with your Vexora account." else "You are using Vexora without signing in.", color = Muted, fontSize = 13.sp)
                            if (state.isAuthenticated) {
                                Spacer(Modifier.height(8.dp))
                                OutlinedTextField(
                                    value = profileCountryCode,
                                    onValueChange = { profileCountryCode = it.take(2).uppercase(Locale.ROOT) },
                                    label = { Text("Country code (ISO-2)") },
                                    singleLine = true
                                )
                                TextButton(onClick = { vm.updateCountryCode(profileCountryCode) }) {
                                    Text("Save country and update Vexora ID", color = Purple)
                                }
                                Text("Vexora ID: ${state.vexoraId ?: "Not assigned yet"}", color = Purple, fontSize = 12.sp)
                                Text("This device: ${state.deviceStatus ?: "Checking approval"}", color = Muted, fontSize = 12.sp)
                                TextButton(onClick = { vm.loadOwnerRequests(); dialog = "owner" }) { Text("Owner device approvals", color = Purple) }
                            }
                        }
                        "owner" -> Column(Modifier.heightIn(max = 420.dp).verticalScroll(rememberScrollState())) {
                            if (state.ownerError != null) Text(state.ownerError!!, color = Color(0xFFFFA6A6), fontSize = 12.sp)
                            if (state.ownerRequests.isEmpty() && state.ownerError == null) Text("No device requests found.", color = Muted, fontSize = 13.sp)
                            state.ownerRequests.forEach { item ->
                                Column(Modifier.fillMaxWidth().padding(vertical = 8.dp).clip(RoundedCornerShape(12.dp)).background(Surface2).padding(10.dp)) {
                                    Text(item.device_name, color = Color.White, fontWeight = FontWeight.SemiBold)
                                    Text("Account: ${item.user_id}", color = Muted, fontSize = 10.sp)
                                    Text("Device: ${item.android_version ?: "Android"} • App ${item.app_version ?: "unknown"}", color = Muted, fontSize = 11.sp)
                                    Text("Battery: ${item.battery_percent?.let { "$it%" } ?: "not shared"} • Country: ${item.country_code ?: "unknown"}", color = Muted, fontSize = 11.sp)
                                    Text("Status: ${item.status}", color = Purple, fontSize = 11.sp)
                                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                        if (item.status == "pending") {
                                            TextButton(onClick = { vm.decideDevice(item.id, "approved") }) { Text("Approve") }
                                            TextButton(onClick = { vm.decideDevice(item.id, "rejected") }) { Text("Reject") }
                                        } else if (item.status == "approved") {
                                            TextButton(onClick = { vm.decideDevice(item.id, "revoked") }) { Text("Revoke") }
                                        }
                                    }
                                }
                            }
                        }
                        "plugins" -> Column(Modifier.heightIn(max = 420.dp).verticalScroll(rememberScrollState())) {
                            Text("VEXORA APP MARKETPLACE", color = Purple, fontSize = 10.sp, fontWeight = FontWeight.Bold)
                            Text("Connect tools as they become available. New integrations can be registered as independent features.", color = Muted, fontSize = 12.sp, modifier = Modifier.padding(vertical = 8.dp))
                            VexoraFeatureRegistry.items.forEach { feature ->
                                Row(Modifier.fillMaxWidth().padding(vertical = 7.dp).clip(RoundedCornerShape(14.dp)).background(Surface2).padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                                    Icon(Icons.Default.Extension, null, tint = Purple)
                                    Spacer(Modifier.width(10.dp))
                                    Column(Modifier.weight(1f)) { Text(feature.title, color = Color.White, fontWeight = FontWeight.SemiBold, fontSize = 13.sp); Text(feature.description, color = Muted, fontSize = 11.sp) }
                                    Text("Coming soon", color = Muted, fontSize = 10.sp)
                                }
                            }
                        }
                        "auth" -> {
                            OutlinedButton(onClick = { vm.startOAuth("google") }, modifier = Modifier.fillMaxWidth(), enabled = !state.authBusy) {
                                Text("Continue with Google", color = Color.White)
                            }
                            Text("OR", color = Muted, fontSize = 11.sp, modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp), textAlign = TextAlign.Center)
                            OutlinedTextField(value = authEmail, onValueChange = { authEmail = it }, label = { Text("Email") }, singleLine = true)
                            Spacer(Modifier.height(8.dp))
                            OutlinedTextField(value = authPassword, onValueChange = { authPassword = it }, label = { Text("Password") }, singleLine = true, visualTransformation = PasswordVisualTransformation())
                            if (state.authError != null) {
                                Spacer(Modifier.height(8.dp))
                                Text(state.authError!!, color = Color(0xFFFFA6A6), fontSize = 12.sp)
                            }
                            if (state.authBusy) {
                                Spacer(Modifier.height(8.dp))
                                CircularProgressIndicator(color = Purple, modifier = Modifier.size(22.dp))
                            }
                            Text("Your account keeps chats and memories private and syncs history across devices.", color = Muted, fontSize = 12.sp, modifier = Modifier.padding(top = 8.dp))
                        }
                        else -> {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text("Voice input mode", modifier = Modifier.weight(1f))
                                Switch(checked = state.voiceMode, onCheckedChange = { vm.toggleVoiceMode() })
                            }
                            Text("API timeout: 75 seconds • automatic connection retry enabled. Speech recognition is provided by Android.", fontSize = 12.sp)
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    when(dialog) {
                        "rename" -> { vm.renameCurrent(rename); dialog = "" }
                        "memory" -> { vm.saveMemory(memoryKey, memoryValue); memoryKey = ""; memoryValue = ""; dialog = "" }
                        "auth" -> vm.authenticate(authEmail, authPassword, authCreateAccount)
                        "profile" -> {
                            if (state.isAuthenticated) { vm.signOut(); dialog = "" } else dialog = "auth"
                        }
                        "owner" -> { vm.loadOwnerRequests() }
                        else -> dialog = ""
                    }
                }, enabled = !state.authBusy) { Text(when(dialog) { "auth" -> if (authCreateAccount) "Create account" else "Sign in"; "profile" -> if (state.isAuthenticated) "Sign out" else "Sign in"; "status", "settings", "plugins", "owner" -> "Refresh"; else -> "Save" }, color = Purple) }
            },
            dismissButton = {
                if (dialog == "auth") {
                    TextButton(onClick = { authCreateAccount = !authCreateAccount }) { Text(if (authCreateAccount) "Back to sign in" else "Create account", color = Muted) }
                } else TextButton(onClick = { dialog = "" }) { Text("Close", color = Muted) }
            }
        )
    }
    if (zoomImage != null) {
        AlertDialog(onDismissRequest = { zoomImage = null }, confirmButton = { TextButton(onClick = { zoomImage = null }) { Text("Close") } },
            text = { AsyncImage(model = zoomImage, contentDescription = "Image preview", modifier = Modifier.fillMaxWidth().heightIn(max = 500.dp)) },
            containerColor = Black)
    }
    if (editTarget != null) {
        AlertDialog(
            onDismissRequest = { editTarget = null },
            containerColor = Color(0xFF15101D),
            title = { Text("Edit message", color = Color.White) },
            text = {
                OutlinedTextField(
                    value = editDraft,
                    onValueChange = { editDraft = it },
                    modifier = Modifier.fillMaxWidth(),
                    minLines = 2,
                    maxLines = 6,
                    placeholder = { Text("Update your message") }
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        editTarget?.let { vm.editMessage(it.id, editDraft) }
                        editTarget = null
                    },
                    enabled = editDraft.isNotBlank()
                ) { Text("Save edit", color = Purple) }
            },
            dismissButton = {
                TextButton(onClick = { editTarget = null }) { Text("Cancel", color = Muted) }
            }
        )
    }
    if (menuMessage != null) {
        AlertDialog(onDismissRequest = { menuMessage = null }, title = { Text("Message actions") },
            text = { Text("This message does not have an edit action.") },
            confirmButton = { TextButton(onClick = { menuMessage = null }) { Text("Close") } },
            containerColor = Surface1)
    }
}



@Composable
private fun VexoraSplashScreen() {
    val logoY = remember { Animatable(-230f) }
    val logoScale = remember { Animatable(0.75f) }
    val logoRotation = remember { Animatable(-8f) }
    val logoAlpha = remember { Animatable(0f) }
    val brandAlpha = remember { Animatable(0f) }

    LaunchedEffect(Unit) {
        val dropEasing = CubicBezierEasing(0.22f, 1.28f, 0.36f, 1f)
        launch {
            logoY.animateTo(14f, tween(522, easing = dropEasing))
            logoY.animateTo(-6f, tween(198, easing = dropEasing))
            logoY.animateTo(0f, tween(180, easing = dropEasing))
        }
        launch {
            logoScale.animateTo(1.04f, tween(522, easing = dropEasing))
            logoScale.animateTo(0.98f, tween(198, easing = dropEasing))
            logoScale.animateTo(1f, tween(180, easing = dropEasing))
        }
        launch { logoRotation.animateTo(0f, tween(522, easing = dropEasing)) }
        launch { logoAlpha.animateTo(1f, tween(522, easing = dropEasing)) }
        launch {
            delay(450)
            brandAlpha.animateTo(1f, tween(500))
        }
    }

    Box(Modifier.fillMaxSize().background(Color.Black)) {
        Canvas(Modifier.fillMaxSize()) {
            drawRect(
                Brush.radialGradient(
                    colors = listOf(Color(0x406D28D9), Color.Transparent),
                    center = Offset(size.width * 0.82f, size.height * 0.10f),
                    radius = size.maxDimension * 0.48f
                )
            )
            drawRect(
                Brush.radialGradient(
                    colors = listOf(Color(0x3D4C1D95), Color.Transparent),
                    center = Offset(size.width * 0.16f, size.height * 0.85f),
                    radius = size.maxDimension * 0.52f
                )
            )
            drawRect(
                Brush.radialGradient(
                    colors = listOf(Color(0x3D1C0C38), Color.Transparent),
                    center = Offset(size.width * 0.50f, size.height * 0.45f),
                    radius = size.maxDimension * 0.72f
                )
            )
        }

        Column(
            modifier = Modifier.align(Alignment.Center),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            Canvas(
                Modifier.size(82.dp)
                    .offset(y = logoY.value.dp)
                    .graphicsLayer {
                        scaleX = logoScale.value
                        scaleY = logoScale.value
                        rotationZ = logoRotation.value
                        alpha = logoAlpha.value
                    }
            ) {
                val glow = Brush.radialGradient(
                    colors = listOf(Color(0x7A7C3AED), Color.Transparent),
                    center = Offset(size.width * 0.52f, size.height * 0.55f),
                    radius = size.width * 0.72f
                )
                drawCircle(brush = glow, radius = size.width * 0.72f)

                val mark = Path().apply {
                    moveTo(size.width * 0.12f, size.height * 0.18f)
                    lineTo(size.width * 0.36f, size.height * 0.18f)
                    lineTo(size.width * 0.55f, size.height * 0.66f)
                    lineTo(size.width * 0.74f, size.height * 0.18f)
                    lineTo(size.width * 0.92f, size.height * 0.18f)
                    lineTo(size.width * 0.61f, size.height * 0.86f)
                    lineTo(size.width * 0.47f, size.height * 0.86f)
                    close()
                }
                drawPath(
                    path = mark,
                    brush = Brush.linearGradient(
                        colorStops = arrayOf(
                            0f to Color(0xFFD946EF),
                            0.52f to Color(0xFF7C3AED),
                            1f to Color(0xFF3B82F6)
                        ),
                        start = Offset.Zero,
                        end = Offset(size.width, size.height)
                    )
                )

                val highlight = Path().apply {
                    moveTo(size.width * 0.24f, size.height * 0.18f)
                    lineTo(size.width * 0.49f, size.height * 0.74f)
                    lineTo(size.width * 0.55f, size.height * 0.62f)
                    lineTo(size.width * 0.36f, size.height * 0.18f)
                    close()
                }
                drawPath(path = highlight, color = Color.White.copy(alpha = 0.22f))
            }

            Text(
                text = "VEXORA",
                modifier = Modifier.graphicsLayer { alpha = brandAlpha.value },
                style = androidx.compose.ui.text.TextStyle(
                    brush = Brush.linearGradient(
                        colorStops = arrayOf(
                            0f to Color.White,
                            0.25f to Color.White,
                            0.70f to Color(0xFFC4B5FD),
                            1f to Color(0xFF818CF8)
                        )
                    ),
                    fontSize = 26.sp,
                    fontWeight = FontWeight.Bold,
                    letterSpacing = 3.64.sp
                )
            )
        }
    }
}

@Composable
private fun DrawerFeatureCard(title: String, subtitle: String, icon: androidx.compose.ui.graphics.vector.ImageVector, modifier: Modifier = Modifier, onClick: () -> Unit) {
    Column(
        modifier.clip(RoundedCornerShape(17.dp))
            .background(Brush.linearGradient(listOf(Color(0xFF38234F), Color(0xFF1B1327), Color(0xFF100D15))))
            .clickable(onClick = onClick)
            .padding(12.dp)
    ) {
        Box(Modifier.size(30.dp).clip(RoundedCornerShape(10.dp)).background(Purple.copy(alpha = .18f)), contentAlignment = Alignment.Center) {
            Icon(icon, null, tint = Color(0xFFC5A5FF), modifier = Modifier.size(17.dp))
        }
        Spacer(Modifier.height(10.dp))
        Text(title, color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
        Text(subtitle, color = Color(0xFFB4A9C1), fontSize = 9.sp, maxLines = 1)
    }
}

@Composable
private fun VoiceWaveform(active: Boolean, level: Float, modifier: Modifier = Modifier) {
    val transition = rememberInfiniteTransition(label = "voice-wave")
    val phase by transition.animateFloat(
        initialValue = 0f,
        targetValue = 6.28f,
        animationSpec = infiniteRepeatable(tween(850, easing = FastOutSlowInEasing), RepeatMode.Restart),
        label = "wave-phase"
    )
    Canvas(modifier) {
        val count = 24
        val gap = size.width / (count * 2f)
        val centerY = size.height / 2f
        for (i in 0 until count) {
            val wave = if (active) (0.25f + 0.75f * kotlin.math.abs(kotlin.math.sin(phase + i * 0.42f))) else 0.18f
            val amplitude = size.height * 0.42f * wave * if (active) level.coerceAtLeast(0.25f) else 0.45f
            val x = gap + i * gap * 2f
            drawLine(
                color = Purple.copy(alpha = if (active) 1f else 0.55f),
                start = Offset(x, centerY - amplitude),
                end = Offset(x, centerY + amplitude),
                strokeWidth = 2.4.dp.toPx(),
                cap = StrokeCap.Round
            )
        }
    }
}

@Composable
private fun ChatImage(url: String, description: String, modifier: Modifier, onImage: (String) -> Unit) {
    val context = LocalContext.current
    var retry by remember(url) { mutableIntStateOf(0) }
    SubcomposeAsyncImage(
        model = ImageRequest.Builder(context)
            .data(url)
            .memoryCacheKey("$url-retry-$retry")
            .diskCacheKey("$url-retry-$retry")
            .crossfade(true)
            .build(),
        contentDescription = description,
        modifier = modifier.clip(RoundedCornerShape(15.dp)).clickable { onImage(url) }
    ) {
        when (painter.state) {
            is AsyncImagePainter.State.Loading -> Box(
                Modifier.fillMaxSize().background(Surface1),
                contentAlignment = Alignment.Center
            ) { CircularProgressIndicator(color = Purple, strokeWidth = 2.dp, modifier = Modifier.size(24.dp)) }
            is AsyncImagePainter.State.Error -> Column(
                Modifier.fillMaxSize().background(Surface1),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center
            ) {
                Text("Image failed to load", color = Muted, fontSize = 11.sp)
                TextButton(onClick = { retry++ }) { Text("Retry", color = Purple) }
            }
            else -> SubcomposeAsyncImageContent()
        }
    }
}

@Composable
private fun CircleIcon(icon: androidx.compose.ui.graphics.vector.ImageVector, label: String, onClick: () -> Unit) {
    IconButton(onClick = onClick, modifier = Modifier.size(42.dp).clip(CircleShape).background(Surface1)) {
        Icon(icon, contentDescription = label, tint = Color.White)
    }
}
@Composable
private fun SheetAction(label: String, icon: androidx.compose.ui.graphics.vector.ImageVector, onClick: () -> Unit) {
    Row(Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 24.dp, vertical = 15.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(icon, null, tint = Purple); Spacer(Modifier.width(16.dp)); Text(label, fontSize = 15.sp)
    }
}
@Composable
private fun MessageItem(message: ChatMessage, onImage: (String) -> Unit, onLongPress: () -> Unit) {
    val isUser = message.role == "user"
    Row(Modifier.fillMaxWidth(), horizontalArrangement = if (isUser) Arrangement.End else Arrangement.Start) {
        Column(Modifier.widthIn(max = 310.dp).pointerInput(message.id) { detectTapGestures(onLongPress = { onLongPress() }) }) {
            if (!isUser) Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Default.AutoAwesome, null, tint = Purple, modifier = Modifier.size(15.dp))
                Spacer(Modifier.width(7.dp)); Text("Vexora", color = Muted, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
            }
            if (message.imageUri != null) ChatImage(message.imageUri, "Attached image", Modifier.padding(top = 6.dp).size(150.dp), onImage)
            if (message.imageUrl != null) ChatImage(message.imageUrl, "Assistant image", Modifier.padding(top = 6.dp).size(220.dp), onImage)
            if (message.text.isNotBlank()) Text(message.text, modifier = Modifier.padding(top = if (isUser) 0.dp else 5.dp).then(if (isUser) Modifier.clip(RoundedCornerShape(20.dp)).background(Surface2).padding(horizontal = 15.dp, vertical = 11.dp) else Modifier.padding(start = 1.dp, top = 2.dp)), color = Color.White, fontSize = 15.sp, lineHeight = 22.sp)
        }
    }
}
