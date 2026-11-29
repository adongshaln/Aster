package com.adong.adchat.ui.media

import android.content.Intent
import android.net.Uri
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.snap
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Logout
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Hd
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.adong.adchat.media.BilibiliTvAuthClient
import com.adong.adchat.media.BilibiliTvPollResult
import com.adong.adchat.media.BilibiliTvQrSession
import com.adong.adchat.media.BilibiliTvSession
import com.adong.adchat.ui.components.AdConfirmDialog
import com.adong.adchat.ui.components.AdModalDialog
import com.adong.adchat.ui.components.AsterLoadingIndicator
import com.adong.adchat.ui.components.AsterPillButton
import com.adong.adchat.ui.components.rememberAdDialogDismissAction
import com.adong.adchat.ui.components.safeCopyText
import com.adong.adchat.ui.theme.*
import com.google.zxing.BarcodeFormat
import com.google.zxing.EncodeHintType
import com.google.zxing.qrcode.QRCodeWriter
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay

@Composable
fun BilibiliAuthDialog(
    currentSession: BilibiliTvSession?,
    onAuthorized: (BilibiliTvSession) -> Unit,
    onLogout: () -> Unit,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val motionEnabled = LocalAsterMotionEnabled.current
    var switchingAccount by remember { mutableStateOf(false) }
    var confirmLogout by remember { mutableStateOf(false) }
    val activeSession = currentSession?.takeIf { !switchingAccount }
    val showingQr = activeSession == null

    val authClient = remember { BilibiliTvAuthClient() }
    var refreshKey by remember { mutableIntStateOf(0) }
    var resumeTrigger by remember { mutableIntStateOf(0) }
    var qrSession by remember { mutableStateOf<BilibiliTvQrSession?>(null) }
    var loadingQr by remember { mutableStateOf(true) }
    var statusText by remember { mutableStateOf("正在申请官方授权码…") }
    var expired by remember { mutableStateOf(false) }
    var errorText by remember { mutableStateOf<String?>(null) }

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) resumeTrigger += 1
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    LaunchedEffect(showingQr, refreshKey) {
        if (!showingQr) return@LaunchedEffect
        loadingQr = true
        expired = false
        errorText = null
        qrSession = null
        statusText = "正在申请官方授权码…"
        try {
            val created = authClient.requestQrCode()
            qrSession = created
            loadingQr = false
            statusText = "可一键跳转本机哔哩哔哩确认，或扫码授权"
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            loadingQr = false
            errorText = error.message ?: "无法连接 B 站授权服务"
        }
    }

    // Immediate poll when returning from the Bilibili app + steady background polling
    LaunchedEffect(showingQr, qrSession?.authCode, resumeTrigger) {
        if (!showingQr) return@LaunchedEffect
        val code = qrSession?.authCode ?: return@LaunchedEffect
        if (expired || errorText != null) return@LaunchedEffect
        var consecutiveFailures = 0
        while (!expired && errorText == null) {
            try {
                when (val result = authClient.pollQrCode(code)) {
                    BilibiliTvPollResult.WaitingScan -> {
                        consecutiveFailures = 0
                    }
                    BilibiliTvPollResult.ScannedWaitingConfirm -> {
                        consecutiveFailures = 0
                        statusText = "已识别，请在哔哩哔哩点击「确认登录」"
                    }
                    BilibiliTvPollResult.Expired -> {
                        expired = true
                        statusText = "授权码已过期，请点击刷新"
                    }
                    is BilibiliTvPollResult.Authorized -> {
                        onAuthorized(result.session)
                        onDismiss()
                        return@LaunchedEffect
                    }
                    is BilibiliTvPollResult.Failed -> {
                        consecutiveFailures += 1
                        if (consecutiveFailures >= 3) {
                            val msg = result.message.ifBlank { "轮询授权状态失败，请重试" }
                            errorText = msg
                            statusText = msg
                            return@LaunchedEffect
                        }
                    }
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                consecutiveFailures += 1
                if (consecutiveFailures >= 4) {
                    val msg = error.message?.takeIf(String::isNotBlank) ?: "网络连接异常，请刷新重试"
                    errorText = msg
                    statusText = msg
                    return@LaunchedEffect
                }
            }
            delay(1800L)
        }
    }

    AdModalDialog(
        title = if (showingQr) "解锁 1080P / 4K 无水印" else "B 站高画质无水印",
        subtitle = if (showingQr) "普通账号解锁 1080P · 大会员解锁 4K / 1080P60" else "已通过官方 TV 接口解锁纯净原画",
        icon = Icons.Rounded.Hd,
        onDismiss = onDismiss,
        content = {
            AnimatedContent(
                targetState = activeSession,
                contentKey = { it != null },
                transitionSpec = {
                    if (motionEnabled) fadeIn(AsterSpring.editorial()) togetherWith fadeOut(AsterSpring.fadeOutSpec())
                    else fadeIn(snap()) togetherWith fadeOut(snap())
                },
                label = "bili-auth-mode"
            ) { session ->
                if (session != null) {
                    Column(
                        Modifier.fillMaxWidth(),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Surface(
                            color = Surface,
                            shape = AsterShape.content,
                            border = BorderStroke(1.dp, Hairline),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                Modifier.padding(horizontal = 16.dp, vertical = 14.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(Icons.Rounded.CheckCircle, null, tint = Sage, modifier = Modifier.size(22.dp))
                                Spacer(Modifier.width(12.dp))
                                Column(Modifier.weight(1f)) {
                                    Text(
                                        session.uname.ifBlank { "已授权账号" },
                                        style = MaterialTheme.typography.titleMedium,
                                        fontWeight = FontWeight.SemiBold
                                    )
                                    Spacer(Modifier.height(2.dp))
                                    Text(
                                        session.vipLabel.ifBlank { "已解锁 1080P 无水印" },
                                        color = AccentInk,
                                        style = MaterialTheme.typography.labelMedium,
                                        fontWeight = FontWeight.Medium
                                    )
                                }
                            }
                        }
                        Text(
                            "普通账号可下载 1080P 无水印，大会员账号自动解锁 1080P60 / 1080P+ / 4K 无水印。授权凭证采用 Android Keystore 硬件加密，仅保存在本机。",
                            color = MutedInk,
                            style = MaterialTheme.typography.bodySmall
                        )
                    }
                } else {
                    Column(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Surface(
                            color = AsterIvoryThumb,
                            shape = AsterShape.card,
                            border = BorderStroke(1.dp, Hairline),
                            modifier = Modifier.size(196.dp)
                        ) {
                            Box(Modifier.fillMaxSize().padding(14.dp), contentAlignment = Alignment.Center) {
                                when {
                                    loadingQr -> AsterLoadingIndicator(size = 28.dp, tint = Accent)
                                    errorText != null -> Text(
                                        errorText.orEmpty(),
                                        color = Danger,
                                        style = MaterialTheme.typography.bodySmall,
                                        textAlign = TextAlign.Center
                                    )
                                    qrSession != null -> PaperQrCode(
                                        content = qrSession!!.authUrl,
                                        dimmed = expired,
                                        modifier = Modifier.fillMaxSize()
                                    )
                                }
                            }
                        }
                        Text(
                            statusText,
                            color = if (expired || errorText != null) Danger else MutedInk,
                            style = MaterialTheme.typography.bodySmall,
                            textAlign = TextAlign.Center
                        )
                        Text(
                            "凭证采用 Android Keystore 硬件加密仅存于本机，随时可退出。",
                            color = MutedInk.copy(alpha = 0.85f),
                            style = MaterialTheme.typography.labelSmall,
                            textAlign = TextAlign.Center
                        )
                    }
                }
            }
        },
        actions = {
            val animatedDismiss = rememberAdDialogDismissAction(onDismiss)
            if (activeSession != null) {
                AsterPillButton(
                    text = "退出绑定",
                    destructive = true,
                    onClick = { confirmLogout = true },
                    modifier = Modifier.weight(1f).height(48.dp)
                )
                AsterPillButton(
                    text = "切换账号",
                    onClick = { switchingAccount = true },
                    modifier = Modifier.weight(1f).height(48.dp)
                )
            } else if (expired || errorText != null) {
                AsterPillButton(
                    text = "取消",
                    onClick = animatedDismiss,
                    modifier = Modifier.weight(1f).height(48.dp)
                )
                AsterPillButton(
                    text = "刷新授权码",
                    icon = Icons.Rounded.Refresh,
                    primary = true,
                    onClick = { refreshKey += 1 },
                    modifier = Modifier.weight(1f).height(48.dp)
                )
            } else {
                AsterPillButton(
                    text = "取消",
                    onClick = animatedDismiss,
                    modifier = Modifier.weight(0.36f).height(48.dp)
                )
                AsterPillButton(
                    text = "打开哔哩哔哩确认",
                    icon = Icons.AutoMirrored.Rounded.OpenInNew,
                    primary = true,
                    enabled = qrSession != null && !loadingQr,
                    onClick = {
                        val url = qrSession?.authUrl ?: return@AsterPillButton
                        if (!openBilibiliConfirmation(context, url)) {
                            val copied = safeCopyText(context, "B站授权链接", url)
                            statusText = if (copied) {
                                "未检测到可用应用，已自动复制授权链接，请粘贴到哔哩哔哩或浏览器打开"
                            } else {
                                "未检测到可打开链接的应用，请使用其他设备扫码授权"
                            }
                        }
                    },
                    modifier = Modifier.weight(0.64f).height(48.dp)
                )
            }
        }
    )

    if (confirmLogout) {
        AdConfirmDialog(
            title = "退出 B 站授权？",
            message = "本机保存的加密凭证会被立即清除，之后解析 B 站链接将回落到基础清晰度。",
            confirmLabel = "退出绑定",
            dismissLabel = "保留",
            icon = Icons.AutoMirrored.Rounded.Logout,
            destructive = true,
            onConfirm = {
                confirmLogout = false
                onLogout()
                onDismiss()
            },
            onDismiss = { confirmLogout = false }
        )
    }
}

private fun openBilibiliConfirmation(context: android.content.Context, authUrl: String): Boolean {
    val encoded = Uri.encode(authUrl)
    val candidates = listOf(
        Uri.parse("bilibili://browser/?url=$encoded"),
        Uri.parse("bilibili://browser?url=$encoded"),
        Uri.parse(authUrl)
    )
    for (uri in candidates) {
        val launched = runCatching {
            context.startActivity(
                Intent(Intent.ACTION_VIEW, uri).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            )
            true
        }.getOrDefault(false)
        if (launched) return true
    }
    return false
}

@Composable
private fun PaperQrCode(
    content: String,
    dimmed: Boolean,
    modifier: Modifier = Modifier
) {
    val matrix = remember(content) {
        runCatching {
            QRCodeWriter().encode(
                content,
                BarcodeFormat.QR_CODE,
                0,
                0,
                mapOf(
                    EncodeHintType.MARGIN to 0,
                    EncodeHintType.CHARACTER_SET to "UTF-8"
                )
            )
        }.getOrNull()
    }
    if (matrix == null) return
    val inkColor = Color(0xFF141413).copy(alpha = if (dimmed) 0.25f else 1f)
    Canvas(modifier) {
        val cols = matrix.width.coerceAtLeast(1)
        val rows = matrix.height.coerceAtLeast(1)
        val cell = minOf(size.width / cols, size.height / rows)
        val offsetX = (size.width - cell * cols) / 2f
        val offsetY = (size.height - cell * rows) / 2f
        val dotSize = cell * 0.92f
        val inset = (cell - dotSize) / 2f
        val radius = CornerRadius(cell * 0.24f, cell * 0.24f)
        for (y in 0 until rows) {
            for (x in 0 until cols) {
                if (matrix.get(x, y)) {
                    drawRoundRect(
                        color = inkColor,
                        topLeft = Offset(offsetX + x * cell + inset, offsetY + y * cell + inset),
                        size = Size(dotSize, dotSize),
                        cornerRadius = radius
                    )
                }
            }
        }
    }
}
