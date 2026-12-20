package tr.hizli.kurulum

import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import androidx.core.content.FileProvider
import java.io.File

   
                                                                                                  
  
                       
                                                                          
                                                                                                           
                                                                                                           
   
@Suppress("DEPRECATION")
object InstallUtils {

    const val GOOGLE_INSTALLER_PKG = "com.google.android.packageinstaller"
    const val VENDING_PKG = "com.android.vending"

    enum class AAStatus { NOT_INSTALLED, PENDING, COMPATIBLE, INCOMPATIBLE }

    fun contentUri(context: Context, apk: File): Uri =
        FileProvider.getUriForFile(context.applicationContext, "${context.packageName}.provider", apk)

                                                                                             
    @Suppress("DEPRECATION")
    @SuppressLint("RequestInstallPackagesPolicy")
    fun classicIntent(context: Context, apk: File): Intent =
        Intent(Intent.ACTION_INSTALL_PACKAGE).apply {
            setDataAndType(contentUri(context, apk), "application/vnd.android.package-archive")
                                                           
            flags = Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK
            putExtra(Intent.EXTRA_NOT_UNKNOWN_SOURCE, true)
            putExtra(Intent.EXTRA_INSTALLER_PACKAGE_NAME, VENDING_PKG)
            putExtra("installerPackageName", VENDING_PKG)
            putExtra("android.intent.extra.INSTALL_REASON", 1)
        }

    fun status(context: Context, pkg: String): AAStatus {
        val pm = context.packageManager
        try {
            pm.getPackageInfo(pkg, 0)
        } catch (e: PackageManager.NameNotFoundException) {
            return AAStatus.NOT_INSTALLED
        }
        return try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                val info = pm.getInstallSourceInfo(pkg)
                val initiating = info.initiatingPackageName
                val installing = info.installingPackageName
                if (initiating == null || installing == null) return AAStatus.PENDING
                val okInitiating = initiating != "com.android.shell" &&
                    (initiating == VENDING_PKG || initiating.contains("packageinstaller"))
                if (installing == VENDING_PKG && okInitiating) AAStatus.COMPATIBLE else AAStatus.INCOMPATIBLE
            } else {
                @Suppress("DEPRECATION")
                when (pm.getInstallerPackageName(pkg)) {
                    null -> AAStatus.INCOMPATIBLE
                    VENDING_PKG -> AAStatus.COMPATIBLE
                    else -> AAStatus.INCOMPATIBLE
                }
            }
        } catch (e: Exception) {
            AAStatus.INCOMPATIBLE
        }
    }

    fun sourceSummary(context: Context, pkg: String): String = try {
        val pm = context.packageManager
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val i = pm.getInstallSourceInfo(pkg)
            "Installed by: ${i.installingPackageName ?: "-"}\nRequested by: ${i.initiatingPackageName ?: "-"}"
        } else {
            @Suppress("DEPRECATION")
            "Installed by: ${pm.getInstallerPackageName(pkg) ?: "-"}"
        }
    } catch (e: Exception) {
        "-"
    }

                                                
    fun installedVersion(context: Context, pkg: String): Long = try {
        val pi = context.packageManager.getPackageInfo(pkg, 0)
        if (Build.VERSION.SDK_INT >= 28) pi.longVersionCode else pi.versionCode.toLong()
    } catch (e: Exception) {
        -1L
    }

                                                             
    fun installedVersionName(context: Context, pkg: String): String? = try {
        context.packageManager.getPackageInfo(pkg, 0).versionName
    } catch (e: Exception) {
        null
    }

    class ApkInfo(val pkg: String, val versionCode: Long, val versionName: String)

    fun apkInfo(context: Context, apk: File): ApkInfo? = try {
        val pm = context.packageManager
        val pi = if (Build.VERSION.SDK_INT >= 33)
            pm.getPackageArchiveInfo(apk.absolutePath, PackageManager.PackageInfoFlags.of(0L))
        else pm.getPackageArchiveInfo(apk.absolutePath, 0)
        pi?.let {
            val code = if (Build.VERSION.SDK_INT >= 28) it.longVersionCode else it.versionCode.toLong()
            ApkInfo(it.packageName, code, it.versionName ?: code.toString())
        }
    } catch (e: Exception) {
        null
    }

                                                                                                
    private val INSTALLERS = listOf(
        "com.android.shell",
        GOOGLE_INSTALLER_PKG,
        "com.android.packageinstaller",
        "com.samsung.android.packageinstaller",
        "com.sec.android.app.samsungapps",
        "com.miui.packageinstaller",
        "com.coloros.packageinstaller",
        "com.oplus.packageinstaller",
        "com.huawei.appmarket"
    )

    fun grantToInstallers(context: Context, uri: Uri) {
        val targets = INSTALLERS.toMutableSet()
        try {
            val test = Intent(Intent.ACTION_INSTALL_PACKAGE).setDataAndType(uri, "application/vnd.android.package-archive")
            val list = if (Build.VERSION.SDK_INT >= 33)
                context.packageManager.queryIntentActivities(test, PackageManager.ResolveInfoFlags.of(0))
            else context.packageManager.queryIntentActivities(test, 0)
            for (ri in list) ri.activityInfo?.packageName?.let { if (it != context.packageName) targets.add(it) }
        } catch (_: Exception) {}
        for (p in targets) try {
            context.grantUriPermission(p, uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
        } catch (_: Exception) {}
    }

    fun isInstalled(context: Context, pkg: String): Boolean = try {
        context.packageManager.getPackageInfo(pkg, 0); true
    } catch (e: Exception) { false }

                                                                     
    fun shizukuManagerPackage(context: Context): String? =
        listOf("moe.shizuku.privileged.api", "moe.shizuku.manager", "rikka.shizuku", "moe.shizuku.manager.dev")
            .firstOrNull { isInstalled(context, it) }

                                                                            
    fun looksRooted(): Boolean = listOf(
        "/system/bin/su", "/system/xbin/su", "/sbin/su", "/su/bin/su",
        "/data/adb/magisk/su", "/data/adb/ksu/bin/su", "/data/local/xbin/su", "/data/local/bin/su"
    ).any { File(it).exists() } || (Build.TAGS?.contains("test-keys") == true)

    val isSamsung get() = Build.MANUFACTURER.equals("samsung", ignoreCase = true)
    val isXiaomi get() = Build.MANUFACTURER.lowercase().let { it.contains("xiaomi") || it.contains("redmi") || it.contains("poco") }
}
