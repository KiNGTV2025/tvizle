package com.umitm0d.tvizle

import android.graphics.Color
import android.Manifest
import android.content.pm.PackageManager
import androidx.car.app.AppManager
import androidx.car.app.CarContext
import androidx.car.app.CarToast
import androidx.car.app.Screen
import androidx.car.app.model.Action
import androidx.car.app.model.ActionStrip
import androidx.car.app.model.CarColor
import androidx.car.app.model.CarIcon
import androidx.car.app.model.Template
import androidx.car.app.navigation.model.NavigationTemplate
import androidx.core.graphics.drawable.IconCompat
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner

class UmitCarScreen(ctx: CarContext) : Screen(ctx) {
    private val mirror = CarMirror(ctx)

    init {
        CarMirror.loadSplit(ctx.applicationContext)
        lifecycle.addObserver(object : DefaultLifecycleObserver {
            override fun onCreate(owner: LifecycleOwner) {
                carContext.getCarService(AppManager::class.java).setSurfaceCallback(mirror)
            }

            override fun onDestroy(owner: LifecycleOwner) {
                mirror.release()
            }
        })
    }

    override fun onGetTemplate(): Template {
        val exit = Action.Builder()
            .setTitle("Çıkış")
            .setOnClickListener { carContext.finishCarApp() }
            .build()
        // Harita / tam ekran düğmesi (yalnızca simge): bölünmüş modda solda TV, sağda yerleşik navigasyon.
        val split = CarMirror.split
        val toggle = Action.Builder()
            .setIcon(CarIcon.Builder(IconCompat.createWithResource(carContext, if (split) R.drawable.ic_car_full else R.drawable.ic_car_split)).build())
            .setOnClickListener {
                val on = !CarMirror.split
                if (on && carContext.checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) != PackageManager.PERMISSION_GRANTED) {
                    runCatching { CarToast.makeText(carContext, "Konum izni yok: telefonda Ayarlar > Uygulamalar > ÜmitTV > İzinler", CarToast.LENGTH_LONG).show() }
                }
                CarMirror.setSplitMode(carContext.applicationContext, on)
                invalidate()
            }
            .build()
        return NavigationTemplate.Builder()
            .setBackgroundColor(CarColor.createCustom(Color.BLACK, Color.BLACK))
            .setActionStrip(ActionStrip.Builder().addAction(exit).build())
            // Haritayı aç/kapat + kaydırma için "pan" modu (liste/harita kaydırmak için önce pan'a dokun)
            .setMapActionStrip(ActionStrip.Builder().addAction(toggle).addAction(Action.PAN).build())
            .build()
    }
}
