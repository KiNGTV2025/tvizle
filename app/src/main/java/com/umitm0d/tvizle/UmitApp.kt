package com.umitm0d.tvizle

import android.app.Activity
import android.app.Application
import android.os.Bundle
import android.util.Log
import java.util.concurrent.ConcurrentHashMap

   
                                                                                                    
                                                                                                          
                                                                                                                          
                                                                                                                
  
                                                                                                             
                                                                                                  
   
class UmitApp : Application() {
    override fun onCreate() {
        super.onCreate()
        UmitBoost.load(this)
    }

    private val safe = ConcurrentHashMap<Application.ActivityLifecycleCallbacks, Application.ActivityLifecycleCallbacks>()

    override fun registerActivityLifecycleCallbacks(callback: Application.ActivityLifecycleCallbacks?) {
        val cl = callback?.javaClass?.classLoader
                                                                                                                                                   
        if (callback == null || callback is SafeCallbacks || cl == null || cl === UmitApp::class.java.classLoader) {
            super.registerActivityLifecycleCallbacks(callback)
            return
        }
        val w = safe.getOrPut(callback) { SafeCallbacks(callback) }
        super.registerActivityLifecycleCallbacks(w)
    }

    override fun unregisterActivityLifecycleCallbacks(callback: Application.ActivityLifecycleCallbacks?) {
        if (callback == null) { super.unregisterActivityLifecycleCallbacks(callback); return }
        super.unregisterActivityLifecycleCallbacks(safe.remove(callback) ?: callback)
    }

    private class SafeCallbacks(private val d: Application.ActivityLifecycleCallbacks) : Application.ActivityLifecycleCallbacks {
        private inline fun g(name: String, block: () -> Unit) {
            try { block() } catch (t: Throwable) {
                runCatching { Log.w("UmitApp", "Eklenti dinleyicisi hata verdi (yok sayıldı): $name " + d.javaClass.name + " " + t) }
            }
        }
        override fun onActivityCreated(activity: Activity, savedInstanceState: Bundle?) = g("onCreate") { d.onActivityCreated(activity, savedInstanceState) }
        override fun onActivityStarted(activity: Activity) = g("onStart") { d.onActivityStarted(activity) }
        override fun onActivityResumed(activity: Activity) = g("onResume") { d.onActivityResumed(activity) }
        override fun onActivityPaused(activity: Activity) = g("onPause") { d.onActivityPaused(activity) }
        override fun onActivityStopped(activity: Activity) = g("onStop") { d.onActivityStopped(activity) }
        override fun onActivitySaveInstanceState(activity: Activity, outState: Bundle) = g("onSave") { d.onActivitySaveInstanceState(activity, outState) }
        override fun onActivityDestroyed(activity: Activity) = g("onDestroy") { d.onActivityDestroyed(activity) }
    }
}
