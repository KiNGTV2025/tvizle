package com.umitm0d.tvizle

import android.content.Context
import android.content.res.Configuration

   
                                                                                                           
                                                                                                            
                                                                                                                   
                      
  
                                                                                                                 
                                                                                                                        
  
                                                                                                                                             
                                                                                 
   
object UiScale {
    const val HEDEF_DP = 1600

    fun wrap(base: Context, car: Boolean): Context {
        if (car) {
            val dpi = CarMirror.dpi
            if (dpi <= 0) return base
            return try {
                val cfg = Configuration(base.resources.configuration)
                cfg.densityDpi = dpi
                base.createConfigurationContext(cfg)
            } catch (_: Throwable) { base }
        }
                                                                                                                           
        return base
    }
}
