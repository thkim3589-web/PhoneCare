package com.phonecare.app.data

import android.app.AppOpsManager
import android.app.admin.DevicePolicyManager
import android.content.ComponentName
import android.content.Context
import android.content.pm.ApplicationInfo
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.os.Build
import android.provider.Settings
import android.provider.Telephony
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.core.app.NotificationManagerCompat
import androidx.core.graphics.drawable.toBitmap
import com.phonecare.app.util.daysAgo

enum class RiskLevel(val label: String) { DANGER("위험"), WARN("주의"), INFO("참고") }

/** 앱에서 발견한 점 하나. points = 위험 점수 */
data class SecurityFlag(val text: String, val points: Int, val kind: FlagKind)

enum class FlagKind { ACCESSIBILITY, ADMIN, LISTENER, HIDDEN, SOURCE, SMS, OVERLAY, INSTALLER, RECENT }

data class SecurityApp(
    val packageName: String,
    val label: String,
    val icon: ImageBitmap?,
    val flags: List<SecurityFlag>,
    val installedFrom: String,
    val installedDaysAgo: Long,
    val sameSigner: Boolean, // 폰케어와 같은 키로 서명 = 내가 만든 앱
) {
    val score: Int get() = flags.sumOf { it.points }
    val level: RiskLevel
        get() = when {
            sameSigner -> RiskLevel.INFO
            score >= 5 -> RiskLevel.DANGER
            score >= 3 -> RiskLevel.WARN
            else -> RiskLevel.INFO
        }
    fun has(kind: FlagKind) = flags.any { it.kind == kind }
}

data class SecurityReport(
    val apps: List<SecurityApp>,
    val checkedCount: Int,
    val checkedAt: Long,
)

/**
 * 보안 점검: 악성 앱이 흔히 쓰는 수법(접근성 악용, 기기 관리자 등록, 아이콘 숨기기,
 * 외부 설치, 문자 권한, 다른 앱 위에 그리기)을 가진 앱을 찾아 위험도 순으로 보여줌.
 * 진짜 백신처럼 악성 코드를 분석하는 게 아니라 '의심 신호'를 모아 보여주는 것.
 */
object SecurityCheck {

    private val trustedStores = mapOf(
        "com.android.vending" to "플레이 스토어",
        "com.sec.android.app.samsungapps" to "갤럭시 스토어",
        "com.skt.skaf.A000Z00040" to "원스토어",
        "com.kt.olleh.storefront" to "원스토어",
        "com.lguplus.appstore" to "원스토어",
        "com.google.android.feedback" to "플레이 스토어",
    )

    // 접근성·관리자 권한을 쓰는 게 정상인 잘 알려진 앱 (이름 앞부분)
    private val knownVendors = listOf("com.google.", "com.samsung.", "com.sec.", "com.android.", "com.microsoft.")

    fun run(context: Context): SecurityReport {
        val pm = context.packageManager
        val me = context.packageName

        val accessibility: Set<String> = componentPackages(
            Settings.Secure.getString(context.contentResolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES),
        )
        val admins: Set<String> = try {
            context.getSystemService(DevicePolicyManager::class.java)?.activeAdmins
                ?.map { it.packageName }?.toSet().orEmpty()
        } catch (e: Exception) {
            emptySet()
        }
        val listeners: Set<String> = try {
            NotificationManagerCompat.getEnabledListenerPackages(context)
        } catch (e: Exception) {
            emptySet()
        }
        val defaultSms: String? = try {
            Telephony.Sms.getDefaultSmsPackage(context)
        } catch (e: Exception) {
            null
        }
        val appOps = context.getSystemService(AppOpsManager::class.java)

        val packages: List<PackageInfo> = try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                pm.getInstalledPackages(PackageManager.PackageInfoFlags.of(PackageManager.GET_PERMISSIONS.toLong()))
            } else {
                @Suppress("DEPRECATION")
                pm.getInstalledPackages(PackageManager.GET_PERMISSIONS)
            }
        } catch (e: Exception) {
            emptyList()
        }

        val out = ArrayList<SecurityApp>()
        var checked = 0
        for (pi in packages) {
            val pkg = pi.packageName
            if (pkg == me) continue
            val ai = pi.applicationInfo ?: continue
            val isSystem = (ai.flags and ApplicationInfo.FLAG_SYSTEM) != 0
            val inAccessibility = pkg in accessibility
            val inAdmin = pkg in admins
            // 순수 시스템 앱은 접근성·관리자로 켜진 경우만 봄
            if (isSystem && !inAccessibility && !inAdmin) continue
            checked++

            val installer = installerOf(pm, pkg)
            val storeName = installer?.let { trustedStores[it] }
            val fromStore = isSystem || storeName != null
            val known = isSystem || knownVendors.any { pkg.startsWith(it) }
            val sameSigner = try {
                pm.checkSignatures(me, pkg) == PackageManager.SIGNATURE_MATCH
            } catch (e: Exception) {
                false
            }
            val granted = grantedPermissions(pi)
            val flags = ArrayList<SecurityFlag>()

            // 출처
            if (!fromStore) {
                flags += SecurityFlag("스토어가 아닌 곳(인터넷·문자 링크·파일)에서 설치됨", 2, FlagKind.SOURCE)
            }
            // 접근성: 화면 내용을 읽고 대신 누를 수 있음 → 악성 앱이 가장 많이 노리는 권한
            if (inAccessibility) {
                val p = when {
                    known -> 0
                    fromStore -> 2
                    else -> 4
                }
                flags += SecurityFlag("접근성 권한 켜짐: 화면 내용을 읽고 대신 누를 수 있어요", p, FlagKind.ACCESSIBILITY)
            }
            // 기기 관리자: 삭제를 막거나 화면을 잠글 수 있음
            if (inAdmin) {
                val p = when {
                    known -> 0
                    fromStore -> 1
                    else -> 4
                }
                flags += SecurityFlag("기기 관리자로 등록됨: 앱 삭제를 막을 수 있어요", p, FlagKind.ADMIN)
            }
            // 알림 읽기: 인증번호를 엿볼 수 있음
            if (pkg in listeners && !known) {
                flags += SecurityFlag("알림 읽기 켜짐: 인증번호 알림을 볼 수 있어요", if (fromStore) 1 else 3, FlagKind.LISTENER)
            }
            // 아이콘 숨김: 사용자가 모르게 숨어 있는 앱
            if (!isSystem && pm.getLaunchIntentForPackage(pkg) == null) {
                flags += SecurityFlag("앱 서랍에 아이콘이 없어요 (숨겨진 앱)", if (fromStore) 1 else 3, FlagKind.HIDDEN)
            }
            // 문자: 기본 문자 앱이 아닌데 문자를 읽거나 보낼 수 있음
            val smsPerms = listOf("android.permission.READ_SMS", "android.permission.RECEIVE_SMS", "android.permission.SEND_SMS")
            if (pkg != defaultSms && smsPerms.any { it in granted }) {
                flags += SecurityFlag("문자를 읽거나 보낼 수 있어요", if (fromStore) 1 else 3, FlagKind.SMS)
            }
            // 다른 앱 위에 표시: 가짜 로그인 화면을 덮어씌울 수 있음
            if (!known && opAllowed(appOps, "android:system_alert_window", ai.uid, pkg)) {
                flags += SecurityFlag("다른 앱 위에 화면을 띄울 수 있어요", if (fromStore) 0 else 2, FlagKind.OVERLAY)
            }
            // 다른 앱 설치 허용
            if (!known && opAllowed(appOps, "android:request_install_packages", ai.uid, pkg)) {
                flags += SecurityFlag("다른 앱을 설치할 수 있게 허용됨", if (fromStore) 0 else 1, FlagKind.INSTALLER)
            }
            val days = daysAgo(pi.firstInstallTime)
            if (days <= 14 && flags.any { it.points > 0 }) {
                flags += SecurityFlag("최근 ${days}일 안에 설치됨", 1, FlagKind.RECENT)
            }

            val meaningful = flags.filter { it.points > 0 || it.kind == FlagKind.ACCESSIBILITY || it.kind == FlagKind.ADMIN }
            if (meaningful.isEmpty()) continue

            val icon = try {
                pm.getApplicationIcon(ai).toBitmap(96, 96).asImageBitmap()
            } catch (e: Exception) {
                null
            }
            out += SecurityApp(
                packageName = pkg,
                label = pm.getApplicationLabel(ai).toString(),
                icon = icon,
                flags = meaningful,
                installedFrom = when {
                    isSystem -> "기본 설치 앱"
                    storeName != null -> storeName
                    installer != null -> "외부 설치 ($installer)"
                    else -> "외부 설치"
                },
                installedDaysAgo = days,
                sameSigner = sameSigner,
            )
        }
        val sorted = out.sortedWith(
            compareBy<SecurityApp> { it.level.ordinal }.thenByDescending { it.score }.thenBy { it.label },
        )
        return SecurityReport(sorted, checked, System.currentTimeMillis())
    }

    /** "pkg/cls:pkg2/cls2" 형식에서 패키지 이름만 */
    private fun componentPackages(s: String?): Set<String> =
        s.orEmpty().split(':').mapNotNull { ComponentName.unflattenFromString(it.trim())?.packageName }.toSet()

    private fun installerOf(pm: PackageManager, pkg: String): String? = try {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            pm.getInstallSourceInfo(pkg).installingPackageName
        } else {
            @Suppress("DEPRECATION")
            pm.getInstallerPackageName(pkg)
        }
    } catch (e: Exception) {
        null
    }

    private fun grantedPermissions(pi: PackageInfo): Set<String> {
        val req = pi.requestedPermissions ?: return emptySet()
        val flags = pi.requestedPermissionsFlags ?: return emptySet()
        val out = HashSet<String>()
        for (i in req.indices) {
            if (i < flags.size && (flags[i] and PackageInfo.REQUESTED_PERMISSION_GRANTED) != 0) out.add(req[i])
        }
        return out
    }

    private fun opAllowed(appOps: AppOpsManager?, op: String, uid: Int, pkg: String): Boolean = try {
        val mode = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            appOps?.unsafeCheckOpNoThrow(op, uid, pkg)
        } else {
            @Suppress("DEPRECATION")
            appOps?.checkOpNoThrow(op, uid, pkg)
        }
        mode == AppOpsManager.MODE_ALLOWED
    } catch (e: Exception) {
        false
    }
}
