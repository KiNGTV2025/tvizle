package com.lagradost.cloudstream3

import android.app.Activity

/**
 * Cloudstream "app" modülündeki MainActivity'nin ÜmitTV karşılığı (YALNIZCA BOŞ KALIP).
 * Bazı .cs3 eklentileri (ör. phisher98 WatchParty) ActivityLifecycleCallbacks içinde bu sınıfı arar;
 * sınıf yoksa her onResume'da NoClassDefFoundError ile uygulama çöker.
 * Manifest'te kayıtlı DEĞİL, hiç başlatılmaz. Paket ve isim DEĞİŞTİRİLMEMELİ.
 */
open class MainActivity : Activity()
