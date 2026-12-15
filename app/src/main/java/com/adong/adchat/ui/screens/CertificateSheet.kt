package com.adong.adchat.ui.screens

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.VerifiedUser
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import com.adong.adchat.data.ApiProfile
import com.adong.adchat.data.NetworkTrust
import com.adong.adchat.data.ServerTrust
import com.adong.adchat.data.trustOrigin
import com.adong.adchat.ui.components.*
import com.adong.adchat.ui.theme.*
import java.security.cert.CertificateExpiredException
import java.security.cert.CertificateNotYetValidException
import java.security.cert.X509Certificate
import java.text.DateFormat
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Accept only a document the user chooses. No connection or credential is sent from this sheet. */
@Composable
internal fun CertificateSheet(
    profile: ApiProfile, onDismiss: () -> Unit, save: (ServerTrust?) -> Unit
) {
    val origin = profile.trustOrigin()
    val resolver = LocalContext.current.applicationContext.contentResolver
    val scope = rememberCoroutineScope()
    var candidate by remember { mutableStateOf<ServerTrust?>(null) }
    var loading by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri == null || origin == null) return@rememberLauncherForActivityResult
        error = null
        loading = true
        candidate = null
        scope.launch {
            try {
                candidate = withContext(Dispatchers.IO) {
                    requireNotNull(resolver.openInputStream(uri)).use { NetworkTrust.read(origin, it) }
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: CertificateExpiredException) {
                error = "证书已经过期，请选择有效证书。"
            } catch (_: CertificateNotYetValidException) {
                error = "证书尚未生效，请核对日期。"
            } catch (_: Exception) {
                error = "无法读取。请选择一份 64 KB 以内、不含私钥的 PEM 或 DER 证书。"
            } finally {
                loading = false
            }
        }
    }
    val current = candidate ?: profile.serverTrust
    // A rotation or a replacement must never show the old fingerprint under a new approval.
    val inspection by key(current) {
        produceState<Result<X509Certificate>?>(null) {
            if (current != null) value = withContext(Dispatchers.Default) {
                runCatching { NetworkTrust.inspect(current) }
            }
        }
    }
    val certificate = inspection?.getOrNull()
    AsterOptionsSheet("服务器证书", profile.name, onDismiss, Icons.Rounded.VerifiedUser) {
        if (origin != null) {
            Text(origin, color = Ink, style = MaterialTheme.typography.titleMedium)
            Text("仅用于这个服务。请选择来自服务器管理员的自签名证书或私有 CA 证书。请勿导入私钥。",
                color = MutedInk, style = MaterialTheme.typography.bodyMedium)
        } else {
            Text("此地址不支持添加证书。请先在服务设置中填写不含用户名和密码的 HTTPS 地址。", color = MutedInk)
        }
        if (profile.reviewLegacyCertificate) {
            Text("此前已为这个服务跳过校验。现在使用系统校验，如无法连接，请选择对应证书。", color = AccentInk)
        }
        AsterReveal(loading) { LinearProgressIndicator(Modifier.fillMaxWidth(), color = Accent) }
        val next = candidate
        AsterScene(current to inspection, "certificate-details") { (entry, result) ->
            val cert = result?.getOrNull()
            if (entry == null) {
                Text("当前使用系统证书", color = MutedInk, style = MaterialTheme.typography.bodySmall)
            } else if (cert != null) {
                Column(Modifier.fillMaxWidth().padding(vertical = 6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(if (entry == profile.serverTrust) "正在使用" else "待确认，请与管理员核对指纹", color = AccentInk,
                        style = MaterialTheme.typography.labelLarge)
                    Text(cert.subjectX500Principal.name.take(320), color = Ink)
                    val scopeLabel = remember(cert) {
                        if (cert.basicConstraints >= 0) "私有 CA · 可验证它签发的服务证书" else {
                            val hosts = runCatching {
                                cert.subjectAlternativeNames.orEmpty().filter { it.firstOrNull() in listOf(2, 7) }
                                    .mapNotNull { it.getOrNull(1) as? String }
                            }.getOrDefault(emptyList())
                            if (hosts.isEmpty()) "证书未列出域名，连接时可能无法通过校验"
                            else "证书地址 · " + hosts.joinToString("、", limit = 6).take(360)
                        }
                    }
                    Text(scopeLabel, color = MutedInk, style = MaterialTheme.typography.bodyMedium)
                    Text("有效期至 " + DateFormat.getDateInstance().format(cert.notAfter), color = MutedInk)
                    Text("SHA-256", color = MutedInk, style = MaterialTheme.typography.labelMedium)
                    SelectionContainer {
                        Text(remember(cert) { NetworkTrust.fingerprint(cert) }, color = Ink, fontFamily = FontFamily.Monospace,
                            style = MaterialTheme.typography.bodySmall)
                    }
                }
            } else if (result?.isFailure == true) {
                Text("证书已失效，请重新选择或恢复系统证书。", color = Danger)
            } else Spacer(Modifier.height(2.dp))
        }
        AsterReveal(error != null) { Text(error.orEmpty(), color = Danger) }
        if (origin != null) AsterPillButton(if (current == null) "选择证书文件" else "重新选择证书",
            { picker.launch(arrayOf("*/*")) }, Modifier.fillMaxWidth(), enabled = !loading, primary = current == null)
        AsterReveal(next != null && certificate != null && !loading) {
            AsterPillButton("核对无误，使用此证书", rememberSheetAction { next?.let(save) },
                Modifier.fillMaxWidth(), primary = true)
        }
        if (profile.serverTrust != null || profile.reviewLegacyCertificate) {
            AsterPillButton("使用系统证书", rememberSheetAction { save(null) }, Modifier.fillMaxWidth(), enabled = !loading)
        }
    }
}
