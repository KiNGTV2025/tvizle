package tr.hizli.kurulum

import java.io.ByteArrayOutputStream
import java.io.DataOutputStream
import java.io.InputStream

   
                                                                                          
                                                                                                         
                                                                                                            
   
object RootUtils {

    fun run(cmd: String): String = try {
        val su = Runtime.getRuntime().exec("su")
        DataOutputStream(su.outputStream).use { os ->
            os.writeBytes(cmd + "\n")
            os.writeBytes("exit\n")
            os.flush()
        }
        su.waitFor()
        (read(su.inputStream) + " " + read(su.errorStream)).trim()
    } catch (e: Exception) {
        "Error: ${e.message}"
    }

    private fun read(s: InputStream): String {
        val bo = ByteArrayOutputStream()
        s.copyTo(bo)
        return bo.toString("UTF-8")
    }

                                           
    fun launchInstallerAsShell(uri: String): Pair<Boolean, String> {
        val v = InstallUtils.VENDING_PKG
        val am = "am start -a android.intent.action.INSTALL_PACKAGE -d $uri" +
            " -t application/vnd.android.package-archive" +
            " --es android.intent.extra.INSTALLER_PACKAGE_NAME $v" +
            " --ez android.intent.extra.NOT_UNKNOWN_SOURCE true" +
            " --es android.intent.extra.REFERRER_NAME android-app://$v" +
            " --ei android.content.pm.extra.INSTALL_REASON 1"
        val out = run("su 2000 -c \"$am\" 2>&1").replace("\n", " ")
        val ok = out.contains("Starting", ignoreCase = true) && !out.contains("Error", ignoreCase = true)
        return ok to out
    }

    fun setInstaller(pkg: String): Boolean {
        val out = run("pm set-installer $pkg ${InstallUtils.VENDING_PKG} 2>&1")
        return out.contains("Success", ignoreCase = true)
    }
}
