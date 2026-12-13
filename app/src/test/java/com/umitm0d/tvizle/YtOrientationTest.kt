package com.umitm0d.tvizle

import org.junit.Assert.assertEquals
import org.junit.Test

class YtOrientationTest {
    @Test fun telefonDikey() = assertEquals(YtOrientation.PORTRAIT, ytOrientationFor(false, 411, false))
    @Test fun tvKutusuYatay() = assertEquals(YtOrientation.LANDSCAPE, ytOrientationFor(true, 540, true))
    @Test fun taninmayanKutuYatay() = assertEquals(YtOrientation.SENSOR_LANDSCAPE, ytOrientationFor(false, 540, true))
    @Test fun yatayTablet() = assertEquals(YtOrientation.SENSOR_LANDSCAPE, ytOrientationFor(false, 800, true))
    @Test fun dikeyPanelliTablet() = assertEquals(YtOrientation.SENSOR_LANDSCAPE, ytOrientationFor(false, 600, false))
}
