package com.example.editor.doctor

import com.example.editor.automation.MoovPlacementStatus
import com.example.editor.automation.Mp4BoxEntry
import com.example.editor.automation.Mp4FastStartRelocator
import java.io.File
import kotlin.math.abs
import kotlin.math.log10
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sqrt

/**
 * Pure Kotlin algorithmic helpers for Phase (9/14):
 * - Pre-Upload Platform Compliance Checker (YouTube Shorts, TikTok, Reels, WhatsApp, Telegram)
 * - Objective Quality Comparison Math (PSNR dB, SSIM, MAE, Changed Pixel %)
 * - MP4 Container Structural Integrity Inspection
 */
object VideoDoctorComplianceAndDiffMath {

  fun inspectMp4Structure(file: File): Pair<Boolean, List<String>> {
    if (!file.exists() || file.length() < 24L) {
      return false to listOf("حجم الملف صغير جداً أو غير مقروء")
    }
    val boxes: List<Mp4BoxEntry> = Mp4FastStartRelocator.readTopLevelBoxes(file)
    if (boxes.isEmpty()) {
      return false to listOf("لا يحتوي على حاوية ISO BMFF قياسية (قد يحتاج إعادة تغليف)")
    }
    val notes = mutableListOf<String>()
    val hasFtyp = boxes.any { it.type == "ftyp" }
    val hasMoov = boxes.any { it.type == "moov" }
    val hasMdat = boxes.any { it.type == "mdat" }
    val parsedSum = boxes.sumOf { it.size }
    val truncatedTail = abs(file.length() - parsedSum) > 64L

    if (!hasFtyp) notes += "ذرة ftyp التعريفية مفقودة"
    if (!hasMoov) notes += "ذرة الفهرس moov مفقودة أو تالفة"
    if (!hasMdat) notes += "ذرة بيانات الوسائط mdat مفقودة"
    if (truncatedTail) notes += "يوجد بيانات زائدة أو مقطوعة خارج الصناديق (${file.length() - parsedSum} بايت)"

    val moovIdx = boxes.indexOfFirst { it.type == "moov" }
    val mdatIdx = boxes.indexOfFirst { it.type == "mdat" }
    if (moovIdx > mdatIdx && mdatIdx >= 0) {
      notes += "ذرة moov متأخرة بعد mdat (يستحسن تهيئة Fast-Start)"
    }
    val healthy = hasMoov && hasMdat && !truncatedTail
    if (healthy && notes.isEmpty()) {
      notes += "بنية الصناديق سليمة ومتوازنة (${boxes.size} ذرات رئيسية)"
    }
    return healthy to notes
  }

  fun evaluatePlatformCompliance(
    report: MediaHealthReport,
    platform: PlatformTarget,
  ): PlatformComplianceReport {
    val checks = mutableListOf<ComplianceCheckItem>()
    val durSec = report.durationMs / 1000.0
    val sizeMb = report.sizeMb
    val codec = report.videoCodecMime.lowercase()
    val audio = report.audioCodecMime.lowercase()

    // 1. Duration
    if (durSec <= platform.maxDurationSec) {
      checks += ComplianceCheckItem(
        titleAr = "المدة الزمنية",
        detailsAr = "${durSec.roundToInt()} ثانية (الحد الأقصى ${platform.maxDurationSec}ث)",
        severity = CheckSeverity.PASS,
      )
    } else {
      checks += ComplianceCheckItem(
        titleAr = "المدة تتجاوز حد المنصة",
        detailsAr = "${durSec.roundToInt()}ث تتجاوز ${platform.maxDurationSec}ث — يُنصح بالقص أو التقسيم",
        severity = CheckSeverity.FAIL,
      )
    }

    // 2. File size
    if (sizeMb <= platform.maxSizeMb) {
      checks += ComplianceCheckItem(
        titleAr = "حجم الملف",
        detailsAr = String.format("%.1f MB ضمن حد %.0f MB", sizeMb, platform.maxSizeMb),
        severity = CheckSeverity.PASS,
      )
    } else {
      checks += ComplianceCheckItem(
        titleAr = "حجم الملف أكبر من الحد المسموح",
        detailsAr = String.format("%.1f MB يتجاوز %.0f MB — يحتاج ضغط ذكي تلقائي", sizeMb, platform.maxSizeMb),
        severity = CheckSeverity.FAIL,
      )
    }

    // 3. Aspect ratio / orientation
    if (platform.preferredVertical) {
      val ratio = report.effectiveHeight.toFloat() / report.effectiveWidth.coerceAtLeast(1).toFloat()
      when {
        report.isVertical && ratio >= 1.55f ->
          checks += ComplianceCheckItem("الأبعاد الطولية (9:16)", "${report.effectiveWidth}×${report.effectiveHeight} مثالي", CheckSeverity.PASS)
        report.isVertical ->
          checks += ComplianceCheckItem("أبعاد طولية قريبة", "${report.effectiveWidth}×${report.effectiveHeight} مقبول وقد يظهر شريط رفيع", CheckSeverity.WARN)
        else ->
          checks += ComplianceCheckItem("الفيديو عرضي وليس طولياً (9:16)", "الأبعاد الحالية ${report.effectiveWidth}×${report.effectiveHeight} — الإصلاح التلقائي سيحوله إلى 9:16", CheckSeverity.FAIL)
      }
    } else {
      val minSide = min(report.effectiveWidth, report.effectiveHeight)
      if (minSide >= platform.minWidthPx) {
        checks += ComplianceCheckItem("الدقة والوضوح", "${report.effectiveWidth}×${report.effectiveHeight}", CheckSeverity.PASS)
      } else {
        checks += ComplianceCheckItem("دقة منخفضة نسبياً", "${report.effectiveWidth}×${report.effectiveHeight} (يُفضل ≥ ${platform.minWidthPx}p)", CheckSeverity.WARN)
      }
    }

    // 4. Codec compatibility (H.264 + AAC + FastStart)
    val isH264OrHevc = codec.contains("avc") || codec.contains("h264") || (platform != PlatformTarget.WHATSAPP && codec.contains("hevc"))
    if (isH264OrHevc) {
      checks += ComplianceCheckItem("ترميز الفيديو", "${codec.ifBlank { "H.264" }} متوافق", CheckSeverity.PASS)
    } else {
      checks += ComplianceCheckItem(
        titleAr = "ترميز قد يسبب إعادة ضغط ثقيلة",
        detailsAr = "${codec.ifBlank { "غير معروف" }} — يُفضل H.264 + AAC في MP4",
        severity = if (platform == PlatformTarget.WHATSAPP) CheckSeverity.FAIL else CheckSeverity.WARN,
      )
    }

    if (audio.isBlank() || audio.contains("mp4a") || audio.contains("aac")) {
      checks += ComplianceCheckItem("ترميز الصوت", audio.ifBlank { "بدون صوت" }, CheckSeverity.PASS)
    } else {
      checks += ComplianceCheckItem("ترميز صوت غير قياسي", "$audio — يُنصح بالتحويل إلى AAC", CheckSeverity.WARN)
    }

    // 5. FPS & Fast-Start
    if (report.fps <= platform.maxFps + 1f) {
      checks += ComplianceCheckItem("معدل الإطارات (FPS)", "${report.fps.roundToInt()} fps مناسب", CheckSeverity.PASS)
    } else {
      checks += ComplianceCheckItem("معدل إطارات مرتفع", "${report.fps.roundToInt()} fps يتجاوز ${platform.maxFps} fps", CheckSeverity.WARN)
    }

    if (report.moovPlacement == MoovPlacementStatus.NEEDS_RELOCATION) {
      checks += ComplianceCheckItem("تهيئة البث السريع Fast-Start", "يفضل نقل moov لبداية الملف لتسريع الرفع", CheckSeverity.WARN)
    } else if (report.moovPlacement == MoovPlacementStatus.ALREADY_FAST_START) {
      checks += ComplianceCheckItem("تهيئة Fast-Start moov", "مفعل وجاهز للبث الفوري", CheckSeverity.PASS)
    }

    val passWeight =
      checks.sumOf {
        when (it.severity) {
          CheckSeverity.PASS -> 100
          CheckSeverity.WARN -> 65
          CheckSeverity.FAIL -> 15
        }.toInt()
      }
    val score = (passWeight / checks.size.coerceAtLeast(1)).coerceIn(0, 100)
    val ready = checks.none { it.severity == CheckSeverity.FAIL }

    val safeHint =
      "أبقِ النصوص والوجوه بعيدة عن ${(platform.topSafeFrac * 100).roundToInt()}% من الأعلى و${(platform.bottomSafeFrac * 100).roundToInt()}% من الأسفل و${(platform.rightSafeFrac * 100).roundToInt()}% من جانب الأزرار."

    return PlatformComplianceReport(
      platform = platform,
      isReadyToUpload = ready,
      scorePercent = score,
      checks = checks,
      safeZoneHintAr = safeHint,
    )
  }

  /**
   * Computes objective frame similarity metrics (PSNR in dB, simplified luminance/contrast/structure SSIM,
   * mean absolute RGB error, and percentage of pixels whose max-channel delta > 12).
   */
  fun computeRgbArraysPsnrAndSsim(
    rgbA: IntArray,
    rgbB: IntArray,
    width: Int,
    height: Int,
  ): QualityDiffMetrics {
    val n = min(rgbA.size, rgbB.size).coerceAtLeast(1)
    var mseSum = 0.0
    var absSum = 0.0
    var changedPixels = 0

    var meanA = 0.0
    var meanB = 0.0
    val lumA = DoubleArray(n)
    val lumB = DoubleArray(n)

    for (i in 0 until n) {
      val cA = rgbA[i]
      val cB = rgbB[i]
      val rA = (cA ushr 16) and 0xFF
      val gA = (cA ushr 8) and 0xFF
      val bA = cA and 0xFF

      val rB = (cB ushr 16) and 0xFF
      val gB = (cB ushr 8) and 0xFF
      val bB = cB and 0xFF

      val dr = (rA - rB).toDouble()
      val dg = (gA - gB).toDouble()
      val db = (bA - bB).toDouble()

      mseSum += (dr * dr + dg * dg + db * db) / 3.0
      val pxAbs = (abs(dr) + abs(dg) + abs(db)) / 3.0
      absSum += pxAbs
      if (max(abs(dr), max(abs(dg), abs(db))) > 12.0) changedPixels++

      val yA = 0.299 * rA + 0.587 * gA + 0.114 * bA
      val yB = 0.299 * rB + 0.587 * gB + 0.114 * bB
      lumA[i] = yA
      lumB[i] = yB
      meanA += yA
      meanB += yB
    }

    meanA /= n
    meanB /= n
    val mse = mseSum / n
    val psnr = if (mse <= 1e-6) 99.0 else (10.0 * log10((255.0 * 255.0) / mse)).coerceIn(0.0, 99.0)

    var varA = 0.0
    var varB = 0.0
    var covAB = 0.0
    for (i in 0 until n) {
      val da = lumA[i] - meanA
      val db = lumB[i] - meanB
      varA += da * da
      varB += db * db
      covAB += da * db
    }
    if (n > 1) {
      varA /= (n - 1)
      varB /= (n - 1)
      covAB /= (n - 1)
    }

    val c1 = (0.01 * 255.0) * (0.01 * 255.0)
    val c2 = (0.03 * 255.0) * (0.03 * 255.0)
    val num = (2.0 * meanA * meanB + c1) * (2.0 * covAB + c2)
    val den = (meanA * meanA + meanB * meanB + c1) * (varA + varB + c2)
    val ssim = if (den <= 1e-9) 1.0 else (num / den).coerceIn(0.0, 1.0)

    return QualityDiffMetrics(
      psnrDb = psnr,
      ssimScore = ssim,
      meanAbsError = absSum / n,
      changedPixelPercent = (changedPixels * 100.0) / n,
    )
  }
}
