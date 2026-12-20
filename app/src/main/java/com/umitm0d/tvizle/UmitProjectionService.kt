package com.umitm0d.tvizle

import com.google.android.apps.auto.sdk.CarActivity
import com.google.android.apps.auto.sdk.CarActivityService

                                                          
class UmitProjectionService : CarActivityService() {
    override fun getCarActivity(): Class<out CarActivity> = UmitProjectionActivity::class.java
}
