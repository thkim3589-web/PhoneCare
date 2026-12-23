package com.phonecare.app.ui

import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.phonecare.app.data.AppUsage
import com.phonecare.app.data.FlagKind
import com.phonecare.app.data.RiskLevel
import com.phonecare.app.data.SecurityApp
import com.phonecare.app.data.SecurityCheck
import com.phonecare.app.data.SecurityReport
import com.phonecare.app.util.agoText
import com.phonecare.app.util.openSettings
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** 마지막 점검 결과 (다른 탭에 다녀와도 유지) */
private object SecurityState {
    var report by mutableStateOf<SecurityReport?>(null)
}

@Composable
fun SecurityScreen(resumeTick: Int) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var running by androidx.compose.runtime.remember { mutableStateOf(false) }
    val report = SecurityState.report

    fun run() {
        running = true
        scope.launch {
            try {
                SecurityState.report = withContext(Dispatchers.IO) { SecurityCheck.run(context) }
            } finally {
                running = false
            }
        }
    }

    // 설정에서 권한을 끄거나 앱을 지우고 돌아오면 결과 새로 고침
    LaunchedEffect(resumeTick) { if (SecurityState.report != null && !running) run() }

    val danger = report?.apps.orEmpty().filter { it.level == RiskLevel.DANGER }
    val warn = report?.apps.orEmpty().filter { it.level == RiskLevel.WARN }
    val info = report?.apps.orEmpty().filter { it.level == RiskLevel.INFO }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        item { ScreenTitle("보안 점검", "해킹·피싱 앱이 자주 쓰는 수법을 가진 앱을 찾아요") }

        item {
            if (running) {
                PremiumCard(Modifier.fillMaxWidth()) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        CircularProgressIndicator(Modifier.size(24.dp), strokeWidth = 3.dp)
                        Spacer(Modifier.width(12.dp))
                        Text("설치된 앱을 하나씩 확인하는 중…")
                    }
                }
            } else {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Button(onClick = { run() }, modifier = Modifier.fillMaxWidth().height(52.dp)) {
                        Text(if (report == null) "🛡️ 보안 점검 시작" else "다시 점검", fontWeight = FontWeight.Bold)
                    }
                    if (report != null) {
                        Text(
                            "마지막 점검: ${agoText(report.checkedAt)} · 앱 ${report.checkedCount}개 확인",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        }

        if (report != null && !running) {
            item { SummaryCard(danger.size, warn.size) }

            if (danger.isNotEmpty()) {
                item { GroupTitle("🚨 위험 — 지금 확인하세요", ScoreBad) }
                items(danger, key = { "d_" + it.packageName }) { SecurityRow(it) }
            }
            if (warn.isNotEmpty()) {
                item { GroupTitle("⚠️ 주의 — 내가 설치한 앱인지 확인하세요", ScoreWarn) }
                items(warn, key = { "w_" + it.packageName }) { SecurityRow(it) }
            }
            if (info.isNotEmpty()) {
                item { GroupTitle("ℹ️ 참고 — 대부분 정상이에요", MaterialTheme.colorScheme.onSurfaceVariant) }
                items(info, key = { "i_" + it.packageName }) { SecurityRow(it) }
            }
        }

        item {
            PremiumCard(Modifier.fillMaxWidth()) {
                SectionHeader("🔍", ScoreGood, "더 확실하게 검사하려면")
                Text(
                    "폰케어는 '의심 신호'를 찾는 점검이에요. 악성 코드 자체를 분석하려면 경찰청 '시티즌코난'으로 한 번 더 검사하세요. " +
                        "Play 스토어 → 프로필 → Play 프로텍트 → 검사도 함께 해보세요.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilledTonalButton(onClick = {
                        openUri(context, "market://search?q=시티즌코난", "https://play.google.com/store/search?q=시티즌코난")
                    }) { Text("시티즌코난 받기") }
                    OutlinedButton(onClick = {
                        openUri(context, "market://details?id=com.google.android.gms", null, playProtect = true)
                    }) { Text("Play 프로텍트") }
                }
                Text(
                    "의심 앱에 은행·카드 정보를 입력한 적이 있다면 바로 은행에 연락하고, 상담은 118(한국인터넷진흥원)로 하세요.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

@Composable
private fun SummaryCard(danger: Int, warn: Int) {
    val (symbol, color, title, desc) = when {
        danger > 0 -> Quad("🚨", ScoreBad, "위험한 앱 ${danger}개", "아래 앱이 내가 설치한 앱이 아니라면 바로 삭제하세요.")
        warn > 0 -> Quad("⚠️", ScoreWarn, "확인이 필요한 앱 ${warn}개", "직접 설치한 앱이면 괜찮아요. 모르는 앱이면 삭제하세요.")
        else -> Quad("✅", ScoreGood, "의심스러운 앱이 없어요", "해킹 앱이 흔히 쓰는 수법을 가진 앱은 찾지 못했어요.")
    }
    PremiumCard(Modifier.fillMaxWidth()) {
        SectionHeader(symbol, color, title)
        Text(desc, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(
            "폰케어·게임부스터처럼 직접 만들어 설치한 앱도 '외부 설치'로 나와요. 그건 정상이에요.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

private data class Quad(val a: String, val b: Color, val c: String, val d: String)

@Composable
private fun GroupTitle(text: String, color: Color) {
    Text(
        text,
        style = MaterialTheme.typography.titleMedium,
        fontWeight = FontWeight.Bold,
        color = color,
        modifier = Modifier.padding(top = 8.dp),
    )
}

@Composable
private fun SecurityRow(app: SecurityApp) {
    val context = LocalContext.current
    val levelColor = when (app.level) {
        RiskLevel.DANGER -> ScoreBad
        RiskLevel.WARN -> ScoreWarn
        RiskLevel.INFO -> MaterialTheme.colorScheme.onSurfaceVariant
    }
    PremiumCard(Modifier.fillMaxWidth()) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            if (app.icon != null) {
                Image(bitmap = app.icon, contentDescription = null, modifier = Modifier.size(42.dp))
            } else {
                Box(
                    Modifier
                        .size(42.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .background(MaterialTheme.colorScheme.surfaceVariant),
                    contentAlignment = Alignment.Center,
                ) { Text("❓") }
            }
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(app.label, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(
                    "${app.installedFrom} · ${if (app.installedDaysAgo <= 0) "오늘" else "${app.installedDaysAgo}일 전"} 설치",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(app.packageName, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.outline, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            Text(app.level.label, color = levelColor, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.labelLarge)
        }
        if (app.sameSigner) {
            Text("✓ 폰케어와 같은 키로 서명된 앱이에요 (직접 만든 앱)", style = MaterialTheme.typography.bodySmall, color = ScoreGood)
        }
        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            app.flags.forEach { f ->
                Text("• " + f.text, style = MaterialTheme.typography.bodySmall)
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilledTonalButton(onClick = { AppUsage.openAppInfo(context, app.packageName) }) { Text("앱 정보·삭제") }
            if (app.has(FlagKind.ACCESSIBILITY)) {
                OutlinedButton(onClick = { context.openSettings(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)) }) { Text("접근성") }
            } else if (app.has(FlagKind.ADMIN)) {
                OutlinedButton(onClick = { context.openSettings(Intent(Settings.ACTION_SECURITY_SETTINGS)) }) { Text("관리자 해제") }
            }
        }
        if (app.has(FlagKind.ADMIN) && app.level != RiskLevel.INFO) {
            Text(
                "기기 관리자 앱은 바로 삭제가 안 돼요. 설정 → 보안 및 개인정보 보호 → 기타 보안 설정 → 기기 관리자 앱에서 먼저 끄고 삭제하세요.",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

private fun openUri(context: android.content.Context, uri: String, fallback: String?, playProtect: Boolean = false) {
    if (playProtect) {
        // Play 프로텍트 화면 (기기마다 다를 수 있어 실패하면 보안 설정)
        try {
            context.startActivity(
                Intent("com.google.android.gms.settings.VERIFY_APPS_SETTINGS").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            )
            return
        } catch (e: Exception) {
        }
        context.openSettings(Intent(Settings.ACTION_SECURITY_SETTINGS))
        return
    }
    try {
        context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(uri)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    } catch (e: Exception) {
        if (fallback != null) {
            try {
                context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(fallback)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            } catch (ignored: Exception) {
            }
        }
    }
}
