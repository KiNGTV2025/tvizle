package tr.hizli.kurulum

import android.annotation.SuppressLint
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.content.pm.PackageManager
import android.os.IBinder
import android.util.Log
import rikka.shizuku.Shizuku
import rikka.shizuku.ShizukuBinderWrapper
import rikka.shizuku.SystemServiceHelper
import java.io.File
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

   
                                                                                             
                                                                                
                                                                                          
                                                             
   
object ShizukuUtils {
    private const val TAG = "Kurulum/Shizuku"

    @Volatile private var service: IMyUserService? = null

    fun isAvailable(): Boolean = try {
        Shizuku.pingBinder()
    } catch (_: Throwable) { false }

    fun hasPermission(): Boolean = try {
        isAvailable() && Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED
    } catch (_: Throwable) { false }

    fun ready() = isAvailable() && hasPermission()

                                                                                                  
    fun launchInstaller(context: Context, apk: File): Boolean {
        val uri = InstallUtils.contentUri(context, apk)
        InstallUtils.grantToInstallers(context, uri)
        val vending = InstallUtils.VENDING_PKG

        @Suppress("DEPRECATION")
        val intent = Intent(Intent.ACTION_INSTALL_PACKAGE).apply {
            setDataAndType(uri, "application/vnd.android.package-archive")
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_GRANT_READ_URI_PERMISSION
            putExtra(Intent.EXTRA_INSTALLER_PACKAGE_NAME, vending)
            putExtra(Intent.EXTRA_NOT_UNKNOWN_SOURCE, true)
            putExtra("android.intent.extra.REFERRER_NAME", "android-app://$vending")
            putExtra("android.content.pm.extra.INSTALL_REASON", 1)
        }

                                                
        if (startAsShell(intent)) return true

                                              
        connect(context)
        val s = service
        if (s?.asBinder()?.pingBinder() == true) {
            try {
                s.execCommand(
                    "am start -a android.intent.action.INSTALL_PACKAGE --grant-read-uri-permission" +
                        " -d $uri -t application/vnd.android.package-archive" +
                        " --es android.intent.extra.INSTALLER_PACKAGE_NAME $vending" +
                        " --ez android.intent.extra.NOT_UNKNOWN_SOURCE true" +
                        " --es android.intent.extra.REFERRER_NAME android-app://$vending" +
                        " --ei android.content.pm.extra.INSTALL_REASON 1"
                )
                return true
            } catch (e: Exception) {
                Log.e(TAG, "UserService am start başarısız", e)
            }
        }
        return false
    }

    @SuppressLint("BlockedPrivateApi", "DiscouragedPrivateApi", "PrivateApi")
    private fun startAsShell(intent: Intent): Boolean = try {
        val binder = SystemServiceHelper.getSystemService("activity_task")
            ?: SystemServiceHelper.getSystemService("activity")
            ?: throw IllegalStateException("activity servisi yok")
        val stub = Class.forName("android.app.IActivityTaskManager\$Stub")
        val asInterface = stub.getDeclaredMethod("asInterface", IBinder::class.java).apply { isAccessible = true }
        val atm = asInterface.invoke(null, ShizukuBinderWrapper(binder)) ?: throw IllegalStateException("ATM null")
        val method = (atm.javaClass.methods + atm.javaClass.declaredMethods).firstOrNull { m ->
            m.name == "startActivityAsUser" && m.parameterTypes.any { it.isAssignableFrom(Intent::class.java) }
        } ?: throw NoSuchMethodException("startActivityAsUser")
        method.isAccessible = true
        val args = arrayOfNulls<Any>(method.parameterTypes.size)
        for (i in method.parameterTypes.indices) {
            val t = method.parameterTypes[i]
            args[i] = when {
                t.isAssignableFrom(Intent::class.java) -> intent
                t == String::class.java -> if (i == 1) "com.android.shell" else null
                t == Int::class.javaPrimitiveType || t == Integer::class.java -> 0
                else -> null
            }
        }
        method.invoke(atm, *args)
        true
    } catch (e: Throwable) {
        Log.e(TAG, "startAsShell başarısız", e)
        false
    }

                                                                                                               
    fun setInstaller(context: Context, pkg: String): Boolean {
        connect(context)
        val s = service ?: return false
        return try {
            s.setInstaller(pkg, InstallUtils.VENDING_PKG); true
        } catch (e: Exception) {
            Log.e(TAG, "setInstaller başarısız", e); false
        }
    }

    private fun args(context: Context) =
        Shizuku.UserServiceArgs(ComponentName(context.applicationContext, MyUserService::class.java))
            .tag("umit_tv_kurulum_service")
            .processNameSuffix("service")
            .daemon(false)
            .version(1)

                                                                                           
    private fun connect(context: Context) {
        if (!ready()) return
        if (service?.asBinder()?.pingBinder() == true) return
        val latch = CountDownLatch(1)
        try {
            Shizuku.bindUserService(args(context), object : ServiceConnection {
                override fun onServiceConnected(name: ComponentName?, binder: IBinder?) {
                    if (binder != null && binder.pingBinder()) service = IMyUserService.Stub.asInterface(binder)
                    latch.countDown()
                }
                override fun onServiceDisconnected(name: ComponentName?) {
                    service = null
                    latch.countDown()
                }
            })
            latch.await(3500, TimeUnit.MILLISECONDS)
        } catch (e: Throwable) {
            Log.e(TAG, "UserService bağlanamadı", e)
        }
    }
}
