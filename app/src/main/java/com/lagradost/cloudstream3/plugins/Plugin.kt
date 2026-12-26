package com.lagradost.cloudstream3.plugins

import android.content.Context
import android.content.res.Resources

   
                                                                    
                                                                                         
                                                                      
                                                                                   
   
abstract class Plugin : BasePlugin() {
    // Compose derleyicisiyle derlenen eklentiler Plugin.$stable statik alanını arıyor
    companion object {
        @JvmField val `$stable`: Int = 8
    }

    @Throws(Throwable::class)
    open fun load(context: Context) {
        load()
    }

                                                                                   
    var resources: Resources? = null

                                                        
    var openSettings: ((context: Context) -> Unit)? = null
}
