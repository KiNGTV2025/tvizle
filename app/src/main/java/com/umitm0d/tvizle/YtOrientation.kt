package com.umitm0d.tvizle

/** YouTube ekranının yönü: yalnızca telefon dikey; tablet ve TV kutusu yatay. */
enum class YtOrientation { PORTRAIT, LANDSCAPE, SENSOR_LANDSCAPE }

/** @param naturalLandscape panelin doğal (döndürülmemiş) hali yatay mı: TV kutuları ve yatay tabletler. */
fun ytOrientationFor(tv: Boolean, smallestWidthDp: Int, naturalLandscape: Boolean): YtOrientation = when {
    tv -> YtOrientation.LANDSCAPE
    smallestWidthDp >= 600 || naturalLandscape -> YtOrientation.SENSOR_LANDSCAPE
    else -> YtOrientation.PORTRAIT
}
