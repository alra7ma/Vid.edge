package com.example.security

import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.BatteryManager
import android.os.Build
import android.os.PowerManager

enum class ExportSafetyLevel(val labelAr: String) {
  SAFE("آمن للتصدير"),
  WARNING("تحذير حرارة أو بطارية منخفضة"),
  BLOCKED_REQUIRES_CHARGING("مؤجّل: يتطلب توصيل الشاحن"),
}

data class DeviceHealthSnapshot(
  val batteryPercent: Int,
  val isCharging: Boolean,
  val batteryTempC: Float,
  val thermalStatusCode: Int,
  val thermalStatusLabelAr: String,
)

data class ExportSafetyDecision(
  val level: ExportSafetyLevel,
  val headlineAr: String,
  val detailAr: String,
  val snapshot: DeviceHealthSnapshot,
)

/**
 * Battery & Thermal Safe Export Guard for Phase (11/14):
 * Reads live BatteryManager (level, temperature, charging state) and PowerManager thermal status (API 29+),
 * protecting long or 4K exports from thermal throttling or unexpected battery drain.
 */
object ThermalAndBatteryGuard {

  fun readDeviceHealth(context: Context): DeviceHealthSnapshot {
    val batteryIntent =
      runCatching {
        context.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
      }.getOrNull()

    val level = batteryIntent?.getIntExtra(BatteryManager.EXTRA_LEVEL, -1) ?: -1
    val scale = batteryIntent?.getIntExtra(BatteryManager.EXTRA_SCALE, 100) ?: 100
    val pct =
      if (level >= 0 && scale > 0) ((level * 100f) / scale).toInt().coerceIn(0, 100)
      else 100

    val status = batteryIntent?.getIntExtra(BatteryManager.EXTRA_STATUS, -1) ?: -1
    val plugged = batteryIntent?.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0) ?: 0
    val isCharging =
      status == BatteryManager.BATTERY_STATUS_CHARGING ||
        status == BatteryManager.BATTERY_STATUS_FULL ||
        plugged != 0

    val rawTemp = batteryIntent?.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, 280) ?: 280
    val tempC = (rawTemp / 10f).coerceIn(0f, 95f)

    val thermalCode =
      if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
        val pm = context.getSystemService(Context.POWER_SERVICE) as? PowerManager
        pm?.currentThermalStatus ?: PowerManager.THERMAL_STATUS_NONE
      } else {
        0
      }

    val thermalLabel =
      when {
        thermalCode >= 4 -> "حرج (${String.format("%.1f", tempC)}°C)"
        thermalCode == 3 -> "مرتفع (${String.format("%.1f", tempC)}°C)"
        thermalCode == 2 -> "متوسط (${String.format("%.1f", tempC)}°C)"
        tempC >= 43f -> "سخونة بطارية (${String.format("%.1f", tempC)}°C)"
        else -> "طبيعي (${String.format("%.1f", tempC)}°C)"
      }

    return DeviceHealthSnapshot(
      batteryPercent = pct,
      isCharging = isCharging,
      batteryTempC = tempC,
      thermalStatusCode = thermalCode,
      thermalStatusLabelAr = thermalLabel,
    )
  }

  /**
   * Pure decision helper (directly unit-testable without Android Context).
   */
  fun evaluateExportSafety(
    batteryPct: Int,
    isCharging: Boolean,
    thermalStatusCode: Int,
    batteryTempC: Float,
    thermalGuardEnabled: Boolean,
    requireChargingForHeavyExports: Boolean,
    isHeavyExport: Boolean,
  ): ExportSafetyDecision {
    val snapshot =
      DeviceHealthSnapshot(
        batteryPercent = batteryPct.coerceIn(0, 100),
        isCharging = isCharging,
        batteryTempC = batteryTempC,
        thermalStatusCode = thermalStatusCode,
        thermalStatusLabelAr =
          when {
            thermalStatusCode >= 3 || batteryTempC >= 43f -> "مرتفعة (${String.format("%.1f", batteryTempC)}°C)"
            thermalStatusCode == 2 || batteryTempC >= 39f -> "دافئة (${String.format("%.1f", batteryTempC)}°C)"
            else -> "طبيعية (${String.format("%.1f", batteryTempC)}°C)"
          },
      )

    if (requireChargingForHeavyExports && isHeavyExport && !isCharging) {
      return ExportSafetyDecision(
        level = ExportSafetyLevel.BLOCKED_REQUIRES_CHARGING,
        headlineAr = "تصدير ثقيل — يُشترط توصيل الشاحن",
        detailAr = "تم تفعيل وضع «التصدير أثناء الشحن فقط». نسبة البطارية الحالية ${snapshot.batteryPercent}%؛ وصّل الشاحن للمتابعة أو عطّل القيد من الإعدادات.",
        snapshot = snapshot,
      )
    }

    if (thermalGuardEnabled) {
      val hotThermal = thermalStatusCode >= 3 || batteryTempC >= 42.0f
      val criticalBattery = batteryPct < 15 && !isCharging
      if (hotThermal && criticalBattery) {
        return ExportSafetyDecision(
          level = ExportSafetyLevel.WARNING,
          headlineAr = "تحذير حرارة مرتفعة وبطارية منخفضة",
          detailAr = "حرارة الجهاز ${String.format("%.1f", batteryTempC)}°C والبطارية ${snapshot.batteryPercent}% فقط. يُنصح بتبريد الهاتف وتوصيل الشاحن قبل التصدير الطويل.",
          snapshot = snapshot,
        )
      }
      if (hotThermal) {
        return ExportSafetyDecision(
          level = ExportSafetyLevel.WARNING,
          headlineAr = "تنبيه الحماية الحرارية",
          detailAr = "درجة حرارة الجهاز مرتفعة (${snapshot.thermalStatusLabelAr}). قد ينخفض أداء المعالج أثناء التصيير الطويل.",
          snapshot = snapshot,
        )
      }
      if (criticalBattery) {
        return ExportSafetyDecision(
          level = ExportSafetyLevel.WARNING,
          headlineAr = "تنبيه انخفاض البطارية (${snapshot.batteryPercent}%)",
          detailAr = "شحن البطارية أقل من 15% والجهاز غير متصل بالشاحن؛ قد ينقطع التصدير إذا نفدت الطاقة.",
          snapshot = snapshot,
        )
      }
    }

    return ExportSafetyDecision(
      level = ExportSafetyLevel.SAFE,
      headlineAr = "الجهاز جاهز للتصدير بأمان",
      detailAr = "البطارية ${snapshot.batteryPercent}% ${if (isCharging) "(قيد الشحن)" else ""} · الحرارة ${snapshot.thermalStatusLabelAr}",
      snapshot = snapshot,
    )
  }

  fun evaluateCurrentDevice(
    context: Context,
    thermalGuardEnabled: Boolean,
    requireChargingForHeavyExports: Boolean,
    isHeavyExport: Boolean,
  ): ExportSafetyDecision {
    val snap = readDeviceHealth(context)
    return evaluateExportSafety(
      batteryPct = snap.batteryPercent,
      isCharging = snap.isCharging,
      thermalStatusCode = snap.thermalStatusCode,
      batteryTempC = snap.batteryTempC,
      thermalGuardEnabled = thermalGuardEnabled,
      requireChargingForHeavyExports = requireChargingForHeavyExports,
      isHeavyExport = isHeavyExport,
    )
  }
}
