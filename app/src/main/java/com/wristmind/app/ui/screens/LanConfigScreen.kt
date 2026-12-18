package com.wristmind.app.ui.screens

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.wear.compose.material3.Button
import androidx.wear.compose.material3.ButtonDefaults
import androidx.wear.compose.material3.CircularProgressIndicator
import androidx.wear.compose.material3.MaterialTheme
import androidx.wear.compose.material3.Text
import com.wristmind.app.R
import com.wristmind.app.lan.QrMatrix
import com.wristmind.app.ui.MainViewModel
import com.wristmind.app.ui.components.AdaptiveWatchListScaffold
import com.wristmind.app.ui.components.RectWatchTitleBar
import com.wristmind.app.ui.components.isRoundWatch
import com.wristmind.app.ui.theme.WristMindColors
import java.net.Inet4Address
import java.net.NetworkInterface
import kotlin.math.floor

@Composable
fun LanConfigScreen(
    viewModel: MainViewModel
) {
    val context = LocalContext.current
    val lanState by viewModel.lanUiState.collectAsStateWithLifecycle()
    val listState = rememberLazyListState()
    val isRound = isRoundWatch()
    val screenMinDp = minOf(
        LocalConfiguration.current.screenWidthDp,
        LocalConfiguration.current.screenHeightDp
    )

    var refreshTick by remember { mutableIntStateOf(0) }
    val wifiIp = remember(refreshTick) { resolveWifiIpv4Address(context) }
    var isQrZoomed by remember { mutableStateOf(false) }

    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner, wifiIp) {
        if (wifiIp == null) {
            viewModel.stopLanServer()
            return@DisposableEffect onDispose {
                viewModel.stopLanServer()
            }
        }
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_START -> viewModel.startLanServer(wifiIp)
                Lifecycle.Event.ON_STOP -> viewModel.stopLanServer()
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
            viewModel.stopLanServer()
        }
    }

    if (isQrZoomed && lanState.qrMatrix != null) {
        val zoomSize = if (isRound) {
            (screenMinDp * 0.60f).dp
        } else {
            (screenMinDp * 0.84f).dp
        }
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(WristMindColors.Background)
                .clickable { isQrZoomed = false },
            contentAlignment = Alignment.Center
        ) {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                QrMatrixCanvas(
                    matrix = lanState.qrMatrix!!,
                    size = zoomSize
                )
                Text(
                    text = stringResource(R.string.lan_tap_shrink),
                    style = MaterialTheme.typography.labelSmall,
                    color = WristMindColors.TextSecondary
                )
            }
        }
        return
    }

    AdaptiveWatchListScaffold(
        listState = listState,
        rectTopBar = {
            RectWatchTitleBar(title = stringResource(R.string.lan_title))
        }
    ) { round ->
        if (round) {
            item(key = "lan_title") {
                Text(
                    text = stringResource(R.string.lan_title),
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = WristMindColors.TextPrimary,
                    textAlign = TextAlign.Center,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(bottom = 2.dp)
                )
            }
        }

        if (wifiIp == null) {
            item(key = "lan_no_wifi") {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(WristMindColors.SurfaceLow)
                        .border(1.dp, WristMindColors.OutlineSubtle, RoundedCornerShape(12.dp))
                        .padding(12.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        text = stringResource(R.string.lan_no_wifi),
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = WristMindColors.Warning
                    )
                    Text(
                        text = stringResource(R.string.lan_no_wifi_hint),
                        style = MaterialTheme.typography.bodySmall,
                        color = WristMindColors.TextSecondary,
                        textAlign = TextAlign.Center
                    )
                    Button(
                        onClick = { refreshTick++ },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(34.dp),
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 2.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = WristMindColors.Accent,
                            contentColor = WristMindColors.OnAccent
                        )
                    ) {
                        Text(
                            text = stringResource(R.string.lan_redetect),
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                }
            }
        } else if (lanState.error != null) {
            item(key = "lan_error") {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(WristMindColors.ErrorContainer)
                        .border(1.dp, WristMindColors.Error.copy(alpha = 0.55f), RoundedCornerShape(12.dp))
                        .padding(10.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Text(
                        text = lanState.error!!,
                        style = MaterialTheme.typography.bodySmall,
                        color = WristMindColors.Error,
                        textAlign = TextAlign.Center
                    )
                    Button(
                        onClick = { viewModel.startLanServer(wifiIp) },
                        modifier = Modifier.height(32.dp),
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 2.dp)
                    ) {
                        Text(
                            text = stringResource(R.string.action_retry),
                            style = MaterialTheme.typography.labelSmall
                        )
                    }
                }
            }
        } else if (lanState.notice != null && lanState.session == null) {
            item(key = "lan_notice") {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(WristMindColors.SurfaceLow)
                        .border(1.dp, WristMindColors.OutlineSubtle, RoundedCornerShape(12.dp))
                        .padding(10.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        text = lanState.notice!!,
                        style = MaterialTheme.typography.bodySmall,
                        color = WristMindColors.Warning,
                        textAlign = TextAlign.Center
                    )
                    Button(
                        onClick = { viewModel.startLanServer(wifiIp) },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(34.dp),
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 2.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = WristMindColors.Accent,
                            contentColor = WristMindColors.OnAccent
                        )
                    ) {
                        Text(
                            text = stringResource(R.string.action_retry),
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                }
            }
        } else {
            val session = lanState.session
            if (session == null) {
                item(key = "lan_starting") {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 24.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        CircularProgressIndicator(modifier = Modifier.size(24.dp))
                    }
                }
            } else {
                if (lanState.syncCount > 0) {
                    item(key = "lan_synced_badge") {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(10.dp))
                                .background(WristMindColors.SuccessContainer)
                                .border(1.dp, WristMindColors.Success.copy(alpha = 0.5f), RoundedCornerShape(10.dp))
                                .padding(horizontal = 8.dp, vertical = 5.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = "✓ 已同步 (${lanState.syncCount})",
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.SemiBold,
                                color = WristMindColors.Success
                            )
                        }
                    }
                }

                item(key = "lan_qr_box") {
                    val qrDisplaySize = if (round) 108.dp else 118.dp
                    Column(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        val matrix = lanState.qrMatrix
                        if (matrix != null) {
                            Box(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(8.dp))
                                    .clickable { isQrZoomed = true }
                            ) {
                                QrMatrixCanvas(
                                    matrix = matrix,
                                    size = qrDisplaySize
                                )
                            }
                            Text(
                                text = stringResource(R.string.lan_tap_zoom),
                                style = MaterialTheme.typography.bodyExtraSmall,
                                color = WristMindColors.TextTertiary
                            )
                        } else {
                            Box(
                                modifier = Modifier.size(qrDisplaySize),
                                contentAlignment = Alignment.Center
                            ) {
                                CircularProgressIndicator(modifier = Modifier.size(20.dp))
                            }
                        }
                    }
                }

                item(key = "lan_pin_url_card") {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .background(WristMindColors.SurfaceLow)
                            .border(1.dp, WristMindColors.OutlineSubtle, RoundedCornerShape(12.dp))
                            .padding(horizontal = 10.dp, vertical = 8.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = stringResource(R.string.lan_pin_label),
                                style = MaterialTheme.typography.labelSmall,
                                color = WristMindColors.TextSecondary
                            )
                            Text(
                                text = session.pin,
                                style = MaterialTheme.typography.titleMedium.copy(
                                    fontFamily = FontFamily.Monospace
                                ),
                                fontWeight = FontWeight.Bold,
                                color = WristMindColors.Accent
                            )
                        }
                        Text(
                            text = session.plainUrl,
                            style = MaterialTheme.typography.bodyExtraSmall.copy(
                                fontFamily = FontFamily.Monospace
                            ),
                            color = WristMindColors.TextPrimary,
                            textAlign = TextAlign.Center
                        )
                    }
                }
            }
        }

        item(key = "lan_bottom_spacer") {
            Spacer(modifier = Modifier.height(2.dp))
        }
    }
}

@Composable
private fun QrMatrixCanvas(
    matrix: QrMatrix,
    size: Dp,
    modifier: Modifier = Modifier
) {
    Canvas(
        modifier = modifier
            .size(size)
            .clip(RoundedCornerShape(8.dp))
            .background(Color.White)
            .padding(6.dp)
    ) {
        val grid = matrix.size
        if (grid <= 0) return@Canvas
        val cellPx = this.size.minDimension / grid.toFloat()
        for (y in 0 until grid) {
            val top = floor(y * cellPx)
            val bottom = floor((y + 1) * cellPx)
            val cellHeight = (bottom - top).coerceAtLeast(1f)
            val rowOffset = y * grid
            for (x in 0 until grid) {
                if (matrix.bits[rowOffset + x]) {
                    val left = floor(x * cellPx)
                    val right = floor((x + 1) * cellPx)
                    drawRect(
                        color = Color.Black,
                        topLeft = Offset(left, top),
                        size = Size((right - left).coerceAtLeast(1f), cellHeight)
                    )
                }
            }
        }
    }
}

private fun resolveWifiIpv4Address(context: Context): String? {
    val cm = context.applicationContext.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
    if (cm != null) {
        val activeNetwork = cm.activeNetwork
        val caps = activeNetwork?.let { cm.getNetworkCapabilities(it) }
        if (caps?.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) == true) {
            val linkProps = cm.getLinkProperties(activeNetwork)
            val candidates = linkProps?.linkAddresses
                ?.mapNotNull { it.address as? Inet4Address }
                ?.filter { !it.isLoopbackAddress && !it.isLinkLocalAddress }
                .orEmpty()
            val preferred = candidates.firstOrNull { it.isSiteLocalAddress } ?: candidates.firstOrNull()
            if (preferred != null) return preferred.hostAddress
        }
    }

    // Fallback for ColorOS / OEM devices where ConnectivityManager activeNetwork lags on Wi-Fi switch.
    val interfaces = runCatching { NetworkInterface.getNetworkInterfaces()?.toList().orEmpty() }
        .getOrDefault(emptyList())
    val fallbackAddrs = interfaces
        .filter { iface ->
            runCatching { iface.isUp && !iface.isLoopback }.getOrDefault(false)
        }
        .sortedByDescending { iface ->
            val lower = iface.name.lowercase()
            when {
                lower.startsWith("wlan") || lower.startsWith("wifi") -> 2
                lower.startsWith("eth") || lower.startsWith("ap") -> 1
                else -> 0
            }
        }
        .flatMap { iface ->
            iface.inetAddresses.toList().filterIsInstance<Inet4Address>()
        }
        .filter { !it.isLoopbackAddress && !it.isLinkLocalAddress }

    return (fallbackAddrs.firstOrNull { it.isSiteLocalAddress } ?: fallbackAddrs.firstOrNull())?.hostAddress
}
