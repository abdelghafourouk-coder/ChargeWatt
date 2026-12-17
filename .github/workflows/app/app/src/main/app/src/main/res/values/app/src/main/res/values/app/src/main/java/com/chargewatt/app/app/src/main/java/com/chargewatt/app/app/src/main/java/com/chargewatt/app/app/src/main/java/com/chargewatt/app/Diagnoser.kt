package com.chargewatt.app

import java.util.Locale
import kotlin.math.max

enum class Level { GOOD, OK, BAD, INFO }

data class Diagnosis(
    val level: Level,
    val title: String,
    val peakW: Double,
    val avgW: Double,
    val notes: List<String>
)

/**
 * "العقل" الذي يحكم على الشاحن والكابل.
 * القياس هو الواط الداخل للبطارية، وهو أقل من واط الشاحن بحوالي 10–20% (حرارة ودوائر)،
 * لذلك يُقارن بـ 85% من القدرة المعلنة.
 */
object Diagnoser {

    private const val EFFICIENCY = 0.85

    private fun w(x: Double) = String.format(Locale.US, "%.1f", x)

    private fun smooth(values: List<Double>, window: Int = 5): List<Double> =
        values.indices.map { i -> values.subList(max(0, i - window + 1), i + 1).average() }

    fun analyze(samples: List<ChargeSample>, chargerW: Double?, phoneMaxW: Double?): Diagnosis {
        if (samples.size < 10) {
            return Diagnosis(Level.INFO, "جارٍ جمع البيانات… انتظر 10 ثوانٍ على الأقل", 0.0, 0.0, emptyList())
        }
        val last = samples.last()
        if (!last.plugged) {
            return Diagnosis(Level.INFO, "الهاتف غير موصول بالشاحن", 0.0, 0.0, emptyList())
        }
        if (!last.currentSupported || samples.all { it.powerW < 0.05 }) {
            return Diagnosis(
                Level.INFO,
                "لا توجد قراءة تيار صالحة. جرّب تطبيق Ampere للتأكد؛ إن لم يعطِ قراءة فالهاتف لا يدعم القياس.",
                0.0, 0.0, emptyList()
            )
        }

        val power = smooth(samples.map { it.powerW })
        val sorted = power.sorted()
        val peak = sorted[((sorted.size - 1) * 0.9).toInt()]
        val avg = power.average()
        val startLevel = samples.first().levelPercent
        val maxTemp = samples.maxOf { it.tempC }

        val notes = mutableListOf<String>()
        if (!last.unitKnown) {
            notes += "جارٍ ضبط وحدة التيار تلقائيًا (تحتاج حوالي 30 ثانية من الشحن)؛ قد تتغيّر القراءة بعدها."
        }
        if (samples.size < 30) notes += "الدقة أفضل بعد دقيقة كاملة من القياس."
        if (last.plugType == PlugType.USB) {
            notes += "الهاتف يرى المصدر كمنفذ USB عادي (حاسوب، أو شاحن/كابل لا يفعّل الشحن السريع)."
        }
        if (maxTemp >= 40) {
            notes += "الحرارة مرتفعة (${w(maxTemp)}°م) والهاتف يخفض الشحن تلقائيًا لحماية البطارية."
        }
        if (startLevel >= 80) {
            notes += "بدأ القياس والبطارية عند $startLevel%؛ الشحن يتباطأ طبيعيًا هنا، فالأفضل الاختبار بين 10% و50%."
        }
        notes += "القياس هو الواط الداخل للبطارية، وهو أقل من واط الشاحن بحوالي 10–20% طبيعيًا."

        val limit = listOfNotNull(chargerW, phoneMaxW).filter { it > 0 }.minOrNull()
        if (limit == null) {
            val kind = when {
                peak < 7 -> "شحن عادي بطيء (حوالي 5 واط)"
                peak < 15 -> "شحن سريع متوسط"
                else -> "شحن سريع"
            }
            return Diagnosis(
                Level.INFO,
                "أقصى قدرة وصلت ≈ ${w(peak)} واط ($kind). أدخل واط الشاحن وأقصى واط لهاتفك ليحكم التطبيق عليهما.",
                peak, avg, notes
            )
        }

        val expected = limit * EFFICIENCY
        val ratio = peak / expected
        val pct = (ratio * 100).toInt()

        var level: Level
        var title: String
        when {
            ratio >= 0.85 -> {
                level = Level.GOOD
                title = "ممتاز: الشاحن والكابل يعطيان $pct% من المتوقع (${w(peak)} من ~${w(expected)} واط)"
            }
            ratio >= 0.6 -> {
                level = Level.OK
                title = "جيد لكن أقل من المتوقع: $pct% (${w(peak)} من ~${w(expected)} واط)"
                notes += "فرق بسيط قد يكون من الكابل أو الحرارة أو استخدام الهاتف أثناء الشحن."
            }
            else -> {
                level = Level.BAD
                title = "ضعيف: وصل ${w(peak)} واط فقط من ~${w(expected)} واط المتوقعة"
                notes += "بدّل الكابل أولًا (أكثر سبب شيوعًا)، ثم جرّب منفذ كهرباء/شاحنًا آخر."
                notes += "تأكد أن بروتوكول الشاحن (PD/PPS/QC/SuperVOOC…) يطابق بروتوكول هاتفك."
                notes += "نظّف منفذ الشحن من الغبار، وأطفئ الشاشة أثناء الاختبار."
            }
        }

        if (level == Level.BAD && startLevel >= 80) {
            level = Level.INFO
            title = "النتيجة غير حاسمة: بدأ القياس عند $startLevel% والشحن يتباطأ طبيعيًا. أعد الاختبار بين 10% و50%."
        }

        return Diagnosis(level, title, peak, avg, notes)
    }
}
