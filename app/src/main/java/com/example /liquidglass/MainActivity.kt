package com.example.liquidglass

import android.content.ActivityNotFoundException
import android.content.Intent
import android.os.Bundle
import android.provider.MediaStore
import android.provider.Settings
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.*
import kotlinx.coroutines.delay
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.roundToInt

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val bars = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT)
        enableEdgeToEdge(bars, bars)
        display?.let { d ->
            d.supportedModes
                .filter { it.physicalWidth == d.mode.physicalWidth }
                .maxByOrNull { it.refreshRate }
                ?.let { m -> window.attributes = window.attributes.apply { preferredDisplayModeId = m.modeId } }
        }
        setContent {
            MaterialTheme(colorScheme = darkColorScheme()) { HomeScreen(::open, ::setBrightness) }
        }
    }

    private fun open(intent: Intent) {
        try {
            startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        } catch (e: ActivityNotFoundException) {
            Toast.makeText(this, "No app available", Toast.LENGTH_SHORT).show()
        }
    }

    private fun setBrightness(value: Float) {
        window.attributes = window.attributes.apply { screenBrightness = value.coerceAtLeast(0.05f) }
    }
}

@Composable
private fun HomeScreen(open: (Intent) -> Unit, setBrightness: (Float) -> Unit) {
    val g = remember { GlassState() }
    LaunchedEffect(Unit) {
        var start = 0L
        var last = 0L
        while (true) withFrameNanos { now ->
            if (start == 0L) { start = now; last = now }
            val k = 1f - exp(-(now - last) / 1e9f * 14f)
            last = now
            g.time = (now - start) / 1e9f
            g.light += (g.target - g.light) * k
            g.press += ((if (g.pressed) 1f else 0f) - g.press) * k
        }
    }
    Box(
        Modifier
            .fillMaxSize()
            .onSizeChanged {
                g.screen = it.toSize()
                g.target = Offset(it.width * 0.3f, it.height * 0.15f)
            }
            .pointerInput(Unit) {
                awaitPointerEventScope {
                    while (true) {
                        val change = awaitPointerEvent(PointerEventPass.Initial).changes.first()
                        g.target = change.position
                        g.pressed = change.pressed
                    }
                }
            }
    ) {
        Canvas(Modifier.fillMaxSize()) { wallpaper(g.wallpaper, g.time, g.screen) }
        DragPanel(g, 200.dp) { Clock() }
        DragPanel(g, 360.dp) { ControlCenter(g, open, setBrightness) }
        Column(
            Modifier.statusBarsPadding().padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            WallpaperSwitcher(g)
            TuningDrawer(g)
        }
        Dock(g, open, Modifier.align(Alignment.BottomCenter).navigationBarsPadding().padding(bottom = 16.dp))
    }
}

@Composable
private fun DragPanel(g: GlassState, top: Dp, content: @Composable ColumnScope.() -> Unit) {
    val density = LocalDensity.current
    var pos by remember { mutableStateOf(with(density) { Offset(24.dp.toPx(), top.toPx()) }) }
    var box by remember { mutableStateOf(IntSize.Zero) }
    LiquidGlass(
        g,
        Modifier
            .offset { pos.round() }
            .width(330.dp)
            .onSizeChanged { box = it }
            .pointerInput(Unit) {
                detectDragGestures { change, drag ->
                    change.consume()
                    val next = pos + drag
                    pos = Offset(
                        next.x.coerceIn(0f, max(0f, g.screen.width - box.width)),
                        next.y.coerceIn(0f, max(0f, g.screen.height - box.height))
                    )
                }
            }
    ) { Column(Modifier.fillMaxWidth().padding(20.dp), content = content) }
}

@Composable
private fun Clock() {
    var now by remember { mutableStateOf(LocalDateTime.now()) }
    LaunchedEffect(Unit) {
        while (true) {
            now = LocalDateTime.now()
            delay(1000 - System.currentTimeMillis() % 1000)
        }
    }
    Text(now.format(DateTimeFormatter.ofPattern("HH:mm:ss")), color = Color.White, fontSize = 48.sp, fontWeight = FontWeight.Light)
    Text(now.format(DateTimeFormatter.ofPattern("EEEE, d MMMM")), color = Color.White.copy(alpha = 0.85f))
}

@Composable
private fun ControlCenter(g: GlassState, open: (Intent) -> Unit, setBrightness: (Float) -> Unit) {
    val resolver = LocalContext.current.contentResolver
    var wifi by remember { mutableStateOf(false) }
    var bluetooth by remember { mutableStateOf(false) }
    var level by remember { mutableFloatStateOf(0.6f) }
    LaunchedEffect(Unit) {
        while (true) {
            wifi = Settings.Global.getInt(resolver, Settings.Global.WIFI_ON, 0) in 1..2
            bluetooth = Settings.Global.getInt(resolver, Settings.Global.BLUETOOTH_ON, 0) in 1..2
            delay(1000)
        }
    }
    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Toggle("Wi-Fi", Icons.Rounded.Wifi, wifi) { open(Intent(Settings.Panel.ACTION_WIFI)) }
        Toggle("Bluetooth", Icons.Rounded.Bluetooth, bluetooth) { open(Intent(Settings.ACTION_BLUETOOTH_SETTINGS)) }
    }
    Spacer(Modifier.height(16.dp))
    Text("Brightness ${(level * 100).roundToInt()}%", color = Color.White)
    DropletSlider(g, level) { level = it; setBrightness(it) }
}

@Composable
private fun RowScope.Toggle(label: String, icon: ImageVector, on: Boolean, click: () -> Unit) {
    Row(
        Modifier
            .weight(1f)
            .clip(CircleShape)
            .background(if (on) Color(0xCC0A84FF) else Color.White.copy(alpha = 0.16f))
            .clickable(onClick = click)
            .padding(14.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(icon, null, tint = Color.White)
        Spacer(Modifier.width(8.dp))
        Text(label, color = Color.White, fontSize = 13.sp)
    }
}

@Composable
private fun DropletSlider(g: GlassState, value: Float, onChange: (Float) -> Unit) {
    var width by remember { mutableIntStateOf(0) }
    val drop = with(LocalDensity.current) { 48.dp.toPx() }
    val travel = (width - drop).coerceAtLeast(1f)
    fun DrawScope.track() {
        val h = 10.dp.toPx()
        val start = Offset(0f, (drop - h) / 2f)
        drawRoundRect(Color.White.copy(alpha = 0.3f), start, Size(width.toFloat(), h), CornerRadius(h / 2))
        drawRoundRect(Color(0xFFFFD60A), start, Size(value * travel + drop / 2, h), CornerRadius(h / 2))
    }
    fun fraction(x: Float, w: Int, h: Int) = ((x - h / 2f) / (w - h).coerceAtLeast(1)).coerceIn(0f, 1f)

    Box(
        Modifier
            .fillMaxWidth()
            .height(48.dp)
            .onSizeChanged { width = it.width }
            .pointerInput(Unit) { detectTapGestures { onChange(fraction(it.x, size.width, size.height)) } }
            .pointerInput(Unit) {
                detectDragGestures { change, _ ->
                    change.consume()
                    onChange(fraction(change.position.x, size.width, size.height))
                }
            }
    ) {
        Canvas(Modifier.fillMaxSize()) { track() }
        LiquidGlass(
            g,
            Modifier.offset { IntOffset((value * travel).roundToInt(), 0) }.size(48.dp),
            corner = 24.dp,
            magnify = 1.6f,
            blurScale = 0f,
            under = { translate(left = -value * travel) { track() } }
        )
    }
}

@Composable
private fun WallpaperSwitcher(g: GlassState) {
    LiquidGlass(g, corner = 24.dp) {
        Row(Modifier.padding(6.dp)) {
            Wallpaper.entries.forEach { w ->
                Text(
                    w.title,
                    Modifier
                        .clip(CircleShape)
                        .background(if (g.wallpaper == w) Color.White.copy(alpha = 0.28f) else Color.Transparent)
                        .clickable { g.wallpaper = w }
                        .padding(horizontal = 14.dp, vertical = 10.dp),
                    color = Color.White,
                    fontSize = 13.sp
                )
            }
        }
    }
}

@Composable
private fun TuningDrawer(g: GlassState) {
    var expanded by remember { mutableStateOf(false) }
    LiquidGlass(g, Modifier.fillMaxWidth(), corner = 24.dp) {
        Column(Modifier.animateContentSize()) {
            Text(
                if (expanded) "Glass Tuning ▴" else "Glass Tuning ▾",
                Modifier.fillMaxWidth().clickable { expanded = !expanded }.padding(16.dp),
                color = Color.White
            )
            if (expanded) Column(Modifier.padding(horizontal = 16.dp)) {
                Tune("Blur radius: ${g.blur.roundToInt()} dp", g.blur, 0f..30f) { g.blur = it }
                Tune("Refraction: ${g.refraction.roundToInt()} dp", g.refraction, 0f..60f) { g.refraction = it }
                Tune("Tint opacity: ${(g.tint * 100).roundToInt()}%", g.tint, 0f..0.6f) { g.tint = it }
            }
        }
    }
}

@Composable
private fun Tune(label: String, value: Float, range: ClosedFloatingPointRange<Float>, set: (Float) -> Unit) {
    Text(label, color = Color.White, fontSize = 13.sp)
    Slider(value = value, onValueChange = set, valueRange = range)
}

private data class DockApp(val label: String, val icon: ImageVector, val color: Color, val intent: () -> Intent)

private val dockApps = listOf(
    DockApp("Phone", Icons.Rounded.Call, Color(0xFF30D158)) { Intent(Intent.ACTION_DIAL) },
    DockApp("Messages", Icons.Rounded.ChatBubble, Color(0xFF32ADE6)) {
        Intent.makeMainSelectorActivity(Intent.ACTION_MAIN, Intent.CATEGORY_APP_MESSAGING)
    },
    DockApp("Camera", Icons.Rounded.PhotoCamera, Color(0xFF8E8E93)) { Intent(MediaStore.INTENT_ACTION_STILL_IMAGE_CAMERA) },
    DockApp("Browser", Icons.Rounded.Language, Color(0xFF5E5CE6)) {
        Intent.makeMainSelectorActivity(Intent.ACTION_MAIN, Intent.CATEGORY_APP_BROWSER)
    }
)

@Composable
private fun Dock(g: GlassState, open: (Intent) -> Unit, modifier: Modifier) {
    LiquidGlass(g, modifier, corner = 36.dp) {
        Row(Modifier.padding(14.dp), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            dockApps.forEach { app ->
                LiquidGlass(
                    g,
                    Modifier.size(64.dp).clip(RoundedCornerShape(18.dp)).clickable { open(app.intent()) },
                    corner = 18.dp
                ) {
                    Box(
                        Modifier
                            .matchParentSize()
                            .background(Brush.verticalGradient(listOf(app.color.copy(alpha = 0.85f), app.color.copy(alpha = 0.35f)))),
                        contentAlignment = Alignment.Center
                    ) { Icon(app.icon, app.label, Modifier.size(32.dp), tint = Color.White) }
                }
            }
        }
    }
}
