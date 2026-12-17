package com.chargewatt.app

import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.BatteryManager
import android.os.SystemClock
import kotlin.math.abs

enum class PlugType(val label: String) {
    NONE("غير موصول"),
    AC("شاحن جداري"),
    USB("منفذ USB"),
    WIRELESS("شحن لاسلكي"),
    UNKNOWN("غير معروف")
}

data class ChargeSample(
    val timeMs: Long,
    val voltageV: Double,
    val currentMa: Double,
    val powerW: Double,
    val levelPercent: Int,
    val tempC: Double,
    val plugType: PlugType,
    val currentSupported: Boolean,
    val unitKnown: Boolean
) {
    val plugged: Boolean get() = plugType != PlugType.NONE
}

/**
 * يقرأ الفولت والتيار من نظام أندرويد ويحسب الواط = فولت × تيار.
 *
 * مشكلة الوحدة: بعض الهواتف تعطي التيار بالميكرو أمبير وبعضها بالميلي أمبير.
 * يعالجها التطبيق بمعايرة تلقائية: يقارن متوسط قراءة التيار مع تغيّر عدّاد الشحنة
 * (CHARGE_COUNTER، وحدته ميكرو أمبير-ساعة دائمًا) خلال 30 ثانية ثم يحفظ الوحدة الصحيحة.
 */
class ChargeReader(context: Context) {

    private val app = context.applicationContext
    private val bm = app.getSystemService(Context.BATTERY_SERVICE) as BatteryManager
    private val prefs = app.getSharedPreferences("calibration", Context.MODE_PRIVATE)

    private enum class CurrentUnit { UNKNOWN, MA, UA }

    private var unit: CurrentUnit =
        runCatching { CurrentUnit.valueOf(prefs.getString("unit", "UNKNOWN") ?: "UNKNOWN") }
            .getOrDefault(CurrentUnit.UNKNOWN)

    // متغيرات نافذة المعايرة
    private var calStartMs = 0L
    private var calStartCounter = 0L
    private var calRawSum = 0.0
    private var calRawN = 0

    fun read(): ChargeSample {
        val now = SystemClock.elapsedRealtime()
        val i: Intent? = app.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))

        val rawV = i?.getIntExtra(BatteryManager.EXTRA_VOLTAGE, 0) ?: 0
        val volts = if (rawV > 100) rawV / 1000.0 else rawV.toDouble()

        val level = i?.getIntExtra(BatteryManager.EXTRA_LEVEL, -1) ?: -1
        val scale = i?.getIntExtra(BatteryManager.EXTRA_SCALE, 100) ?: 100
        val percent = if (level >= 0 && scale > 0) level * 100 / scale else -1

        val temp = (i?.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, 0) ?: 0) / 10.0
        val status = i?.getIntExtra(BatteryManager.EXTRA_STATUS, -1) ?: -1
        val plugType = when (i?.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0) ?: 0) {
            0 -> PlugType.NONE
            BatteryManager.BATTERY_PLUGGED_AC -> PlugType.AC
            BatteryManager.BATTERY_PLUGGED_USB -> PlugType.USB
            BatteryManager.BATTERY_PLUGGED_WIRELESS -> PlugType.WIRELESS
            else -> PlugType.UNKNOWN
        }

        val rawI = bm.getIntProperty(BatteryManager.BATTERY_PROPERTY_CURRENT_NOW)
        val supported = rawI != Int.MIN_VALUE
        val absRaw = if (supported) abs(rawI.toLong()) else 0L
        val charging = plugType != PlugType.NONE && status == BatteryManager.BATTERY_STATUS_CHARGING

        if (supported) {
            val counter = bm.getIntProperty(BatteryManager.BATTERY_PROPERTY_CHARGE_COUNTER)
            calibrate(now, absRaw, counter, charging)
        }

        // قيمة ≥ 30000 لا يمكن أن تكون ميلي أمبير في هاتف (30 أمبير) فهي ميكرو أمبير حتمًا
        if (unit == CurrentUnit.UNKNOWN && absRaw >= 30_000) setUnit(CurrentUnit.UA)

        var ma = when (unit) {
            CurrentUnit.UA -> absRaw / 1000.0
            else -> absRaw.toDouble() // MA أو غير معروف بعد: نفترض ميلي أمبير مؤقتًا
        }
        // عند الامتلاء الكامل تكون القراءة تيار صيانة صغيرًا وقد تُفهم وحدته خطأً
        if (status == BatteryManager.BATTERY_STATUS_FULL) ma = 0.0

        val power = volts * ma / 1000.0
        return ChargeSample(
            timeMs = System.currentTimeMillis(),
            voltageV = volts,
            currentMa = ma,
            powerW = power,
            levelPercent = percent,
            tempC = temp,
            plugType = plugType,
            currentSupported = supported,
            unitKnown = unit != CurrentUnit.UNKNOWN
        )
    }

    private fun calibrate(now: Long, absRaw: Long, counter: Int, charging: Boolean) {
        if (unit != CurrentUnit.UNKNOWN) return
        if (!charging || counter <= 0) {
            resetCalibration()
            return
        }
        if (calStartMs == 0L) {
            calStartMs = now
            calStartCounter = counter.toLong()
            calRawSum = 0.0
            calRawN = 0
        }
        calRawSum += absRaw
        calRawN++

        val dtSec = (now - calStartMs) / 1000.0
        if (dtSec < 30) return

        val deltaUah = abs(counter.toLong() - calStartCounter).toDouble()
        val fromCounterMa = deltaUah * 3.6 / dtSec // µAh/s → mA
        val avgRaw = calRawSum / calRawN

        if (fromCounterMa < 50 || avgRaw <= 0) {
            resetCalibration() // بيانات غير كافية، أعد المحاولة
            return
        }
        val ratio = avgRaw / fromCounterMa
        when {
            ratio in 0.4..2.5 -> setUnit(CurrentUnit.MA)
            ratio in 400.0..2500.0 -> setUnit(CurrentUnit.UA)
            else -> resetCalibration()
        }
    }

    private fun resetCalibration() {
        calStartMs = 0L
        calRawN = 0
        calRawSum = 0.0
    }

    private fun setUnit(u: CurrentUnit) {
        unit = u
        prefs.edit().putString("unit", u.name).apply()
    }
}
