package com.umitm0d.tvizle

                                                                                 
enum class YtOrientation { PORTRAIT, LANDSCAPE, SENSOR_LANDSCAPE }

                                                                                                           
fun ytOrientationFor(tv: Boolean, smallestWidthDp: Int, naturalLandscape: Boolean): YtOrientation = when {
    tv -> YtOrientation.LANDSCAPE
    smallestWidthDp >= 600 || naturalLandscape -> YtOrientation.SENSOR_LANDSCAPE
    else -> YtOrientation.PORTRAIT
}
