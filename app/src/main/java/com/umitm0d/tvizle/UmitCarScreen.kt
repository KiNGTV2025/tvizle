package com.umitm0d.tvizle

import android.graphics.Color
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
                CarLog.w(carContext, "ekran: onCreate, yüzey dinleyicisi kuruluyor")
                runCatching { carContext.getCarService(AppManager::class.java).setSurfaceCallback(mirror) }.onFailure { CarLog.w(carContext, "setSurfaceCallback hatası", it) }
            }

            override fun onDestroy(owner: LifecycleOwner) {
                mirror.release()
            }
        })
    }

    /** 28.4: şablon kurulurken (host doğrulaması dahil) hata olursa araç ekranı "beklenmedik hata"ya düşmesin:
     *  sade yedek şablonla yüzey (tam ekran video) yine çalışsın; hata günlüğe yazılır. */
    override fun onGetTemplate(): Template {
        return try { fullTemplate() } catch (t: Throwable) {
            CarLog.w(carContext, "şablon kurulamadı, yedek şablon kullanılıyor", t)
            runCatching { CarToast.makeText(carContext, "Şablon: ${t.javaClass.simpleName} ${t.message ?: ""}".take(120), CarToast.LENGTH_LONG).show() }
            // NavigationTemplate zorunlu olarak en az bir ActionStrip eylemi ister.
            // Önceki yedek şablonda ActionStrip olmadığı için build() tekrar hata
            // fırlatıyor ve araç hostu "beklenmedik hata" ekranına düşüyordu.
            val fallbackExit = Action.Builder()
                .setIcon(CarIcon.Builder(IconCompat.createWithResource(carContext, R.drawable.ic_pl_close)).build())
                .setOnClickListener { carContext.finishCarApp() }
                .build()
            NavigationTemplate.Builder()
                .setBackgroundColor(CarColor.createCustom(Color.BLACK, Color.BLACK))
                .setActionStrip(ActionStrip.Builder().addAction(fallbackExit).build())
                .build()
        }
    }

    private fun fullTemplate(): Template {
        // Yalnızca simgeli çıkış eylemi (başlıklı eylem bazı host sürümlerinde reddediliyor).
        val exit = Action.Builder()
            .setIcon(CarIcon.Builder(IconCompat.createWithResource(carContext, R.drawable.ic_pl_close)).build())
            .setOnClickListener { carContext.finishCarApp() }
            .build()
        CarLog.w(carContext, "şablon: tam şablon kuruluyor (API=${carContext.carAppApiLevel})")
        // 28.8: Bu sürüm yalnızca tam ekran video oynatıcıdır; bölünmüş harita düğmesi kaldırıldı (CarMainActivity zaten
        // bölünmüş modu her açılışta kapatıyor). PAN / panModeListener Car API 2+ ister: eski host'ta şablon reddedilip
        // "beklenmedik hata" verdiği için yalnızca destekleniyorsa eklenir.
        val b = NavigationTemplate.Builder()
            .setBackgroundColor(CarColor.createCustom(Color.BLACK, Color.BLACK))
            .setActionStrip(ActionStrip.Builder().addAction(exit).build())
        if (carContext.carAppApiLevel >= 2) {
            b.setPanModeListener { on -> CarLog.w(carContext, "pan modu: $on") }
            b.setMapActionStrip(ActionStrip.Builder().addAction(Action.PAN).build())
        }
        return b.build()
    }
}
