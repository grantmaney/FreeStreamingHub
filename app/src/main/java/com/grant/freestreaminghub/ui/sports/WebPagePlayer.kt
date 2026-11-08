package com.grant.freestreaminghub.ui.sports

import android.annotation.SuppressLint
import android.graphics.Bitmap
import android.net.Uri
import android.os.SystemClock
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.FrameLayout
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import com.grant.freestreaminghub.ui.components.Keys
import com.grant.freestreaminghub.ui.theme.Hub
import kotlinx.coroutines.delay
import kotlin.math.roundToInt

/**
 * A game page from the second stream site, in the built-in browser (Android's WebView). That
 * site's player only runs inside its own page, so the app can't take the video out and play it
 * itself the way it does for the first site.
 *
 * The remote drives an on-screen pointer: arrows move it (faster while held), OK clicks where it
 * points, and at the top or bottom edge the page scrolls. Back leaves full screen first, then
 * the page. Pop-ups and jumps to other sites (ads) are blocked; the page's own player frames
 * load normally. Not used on the PC (see the desktop app's own copy of this file).
 */
@SuppressLint("SetJavaScriptEnabled")
@Composable
fun WebPagePlayer(url: String, title: String, onExit: () -> Unit) {
    val host = remember(url) { Uri.parse(url).host.orEmpty().removePrefix("www.") }
    var web by remember { mutableStateOf<WebView?>(null) }
    var container by remember { mutableStateOf<FrameLayout?>(null) }
    // The page's player in full screen (it hands us its own view to show).
    var fullView by remember { mutableStateOf<View?>(null) }
    var fullCallback by remember { mutableStateOf<WebChromeClient.CustomViewCallback?>(null) }
    var loading by remember { mutableStateOf(true) }

    // Pointer position in pixels, and when it last moved (it fades out when idle).
    var px by remember { mutableFloatStateOf(-1f) }
    var py by remember { mutableFloatStateOf(-1f) }
    var areaW by remember { mutableIntStateOf(0) }
    var areaH by remember { mutableIntStateOf(0) }
    var movedAt by remember { mutableLongStateOf(SystemClock.uptimeMillis()) }
    var repeats by remember { mutableIntStateOf(0) }
    var hint by remember { mutableStateOf(true) }
    val focus = remember { FocusRequester() }

    fun exitFull() {
        fullCallback?.onCustomViewHidden()
        fullView?.let { container?.removeView(it) }
        fullView = null; fullCallback = null
    }

    BackHandler {
        when {
            fullView != null -> exitFull()
            else -> onExit()
        }
    }
    LaunchedEffect(Unit) { focus.requestFocus() }
    LaunchedEffect(Unit) { delay(8_000); hint = false }
    DisposableEffect(Unit) {
        onDispose {
            web?.apply { stopLoading(); loadUrl("about:blank"); destroy() }
        }
    }

    fun click() {
        val target = container ?: return
        val t = SystemClock.uptimeMillis()
        val down = MotionEvent.obtain(t, t, MotionEvent.ACTION_DOWN, px, py, 0)
        val up = MotionEvent.obtain(t, t + 60, MotionEvent.ACTION_UP, px, py, 0)
        target.dispatchTouchEvent(down); target.dispatchTouchEvent(up)
        down.recycle(); up.recycle()
    }

    Box(
        Modifier.fillMaxSize().background(Color.Black)
            .onSizeChanged { areaW = it.width; areaH = it.height; if (px < 0) { px = it.width / 2f; py = it.height / 2f } }
            .focusRequester(focus)
            .focusable()
            .onPreviewKeyEvent { ev ->
                val step = { 14f + 6f * repeats.coerceAtMost(8) }
                val isDown = ev.type == KeyEventType.KeyDown
                if (!isDown) { if (ev.type == KeyEventType.KeyUp) repeats = 0; return@onPreviewKeyEvent ev.key in POINTER_KEYS }
                repeats = if (ev.nativeKeyEvent.repeatCount > 0) repeats + 1 else 0
                movedAt = SystemClock.uptimeMillis()
                when (ev.key) {
                    Key.DirectionLeft -> { px = (px - step()).coerceIn(0f, areaW - 1f); true }
                    Key.DirectionRight -> { px = (px + step()).coerceIn(0f, areaW - 1f); true }
                    Key.DirectionUp -> {
                        if (py <= 4f) web?.scrollBy(0, -step().roundToInt() * 3) else py = (py - step()).coerceAtLeast(0f)
                        true
                    }
                    Key.DirectionDown -> {
                        if (py >= areaH - 5f) web?.scrollBy(0, step().roundToInt() * 3) else py = (py + step()).coerceAtMost(areaH - 1f)
                        true
                    }
                    Key.DirectionCenter, Key.Enter, Key.NumPadEnter -> { if (ev.nativeKeyEvent.repeatCount == 0) click(); true }
                    else -> false
                }
            },
    ) {
        AndroidView(
            modifier = Modifier.fillMaxSize(),
            factory = { ctx ->
                FrameLayout(ctx).also { frame ->
                    val view = WebView(ctx).apply {
                        layoutParams = FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
                        setBackgroundColor(android.graphics.Color.BLACK)
                        // The remote drives the pointer; the page itself never takes key focus.
                        isFocusable = false
                        isFocusableInTouchMode = false
                        settings.apply {
                            javaScriptEnabled = true
                            domStorageEnabled = true
                            mediaPlaybackRequiresUserGesture = false
                            // window.open() (pop-up ads) does nothing.
                            setSupportMultipleWindows(false)
                            javaScriptCanOpenWindowsAutomatically = false
                            loadWithOverviewMode = true
                            useWideViewPort = true
                            mixedContentMode = WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE
                        }
                        webViewClient = object : WebViewClient() {
                            // The page itself stays on its site; links and redirects elsewhere (ads)
                            // are dropped. Player frames inside the page aren't affected.
                            override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
                                if (!request.isForMainFrame) return false
                                val h = request.url.host.orEmpty().removePrefix("www.")
                                return !(h == host || h.endsWith(".$host"))
                            }
                            override fun onPageStarted(view: WebView, url: String?, favicon: Bitmap?) { loading = true }
                            override fun onPageFinished(view: WebView, url: String?) { loading = false }
                        }
                        webChromeClient = object : WebChromeClient() {
                            override fun onShowCustomView(v: View, callback: CustomViewCallback) {
                                fullView?.let { frame.removeView(it) }
                                frame.addView(v, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
                                fullView = v; fullCallback = callback
                            }
                            override fun onHideCustomView() {
                                fullView?.let { frame.removeView(it) }
                                fullView = null; fullCallback = null
                            }
                        }
                        loadUrl(url)
                    }
                    frame.addView(view)
                    web = view
                    container = frame
                }
            },
        )

        // The pointer: visible while moving, fades to a dot after 3 s still.
        var now by remember { mutableLongStateOf(SystemClock.uptimeMillis()) }
        LaunchedEffect(Unit) { while (true) { delay(500); now = SystemClock.uptimeMillis() } }
        val idle = now - movedAt > 3_000
        val density = LocalDensity.current
        if (px >= 0) {
            val sizeDp = 26.dp
            Canvas(
                Modifier
                    .offset { IntOffset(px.roundToInt(), py.roundToInt()) }
                    .size(sizeDp),
            ) {
                val s = size.minDimension
                val arrow = Path().apply {
                    moveTo(0f, 0f); lineTo(0f, s * 0.9f); lineTo(s * 0.25f, s * 0.68f)
                    lineTo(s * 0.42f, s); lineTo(s * 0.55f, s * 0.94f); lineTo(s * 0.4f, s * 0.62f)
                    lineTo(s * 0.7f, s * 0.62f); close()
                }
                val alpha = if (idle) 0.35f else 1f
                drawPath(arrow, Color.White.copy(alpha = alpha))
                drawPath(arrow, Color.Black.copy(alpha = alpha), style = Stroke(width = with(density) { 1.5.dp.toPx() }))
                drawCircle(Color.White.copy(alpha = alpha * 0.25f), radius = s * 0.5f, center = Offset(0f, 0f))
            }
        }

        if (hint || loading) {
            Text(
                if (loading) "Loading $title…"
                else "Arrows move the pointer · ${Keys.OK} clicks (press the player's play, then its full-screen button) · Back leaves",
                style = MaterialTheme.typography.bodyMedium,
                color = Color.White,
                modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = 24.dp)
                    .background(Color.Black.copy(alpha = 0.7f), RoundedCornerShape(8.dp))
                    .padding(horizontal = 16.dp, vertical = 8.dp),
            )
        }
    }
}

private val POINTER_KEYS = setOf(Key.DirectionLeft, Key.DirectionRight, Key.DirectionUp, Key.DirectionDown, Key.DirectionCenter, Key.Enter, Key.NumPadEnter)
