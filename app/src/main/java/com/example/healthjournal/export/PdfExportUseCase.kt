package com.example.healthjournal.export
import com.example.healthjournal.R

import android.content.Context
import android.net.Uri
import com.example.healthjournal.data.JournalRepository
import com.example.healthjournal.data.local.JournalEntry
import com.example.healthjournal.data.local.MealLogDao
import com.example.healthjournal.data.local.UnitConverter
import com.example.healthjournal.data.local.WaterLogDao
import com.example.healthjournal.domain.MealSlot
import com.itextpdf.io.image.ImageDataFactory
import com.itextpdf.kernel.pdf.PdfDocument
import com.itextpdf.kernel.pdf.PdfWriter
import com.itextpdf.layout.Document
import com.itextpdf.layout.element.Image
import com.itextpdf.layout.element.Paragraph
import com.itextpdf.layout.properties.TextAlignment
import java.io.File
import java.text.SimpleDateFormat
import java.time.ZoneId
import java.util.*
import kotlin.math.roundToInt

class PdfExportUseCase(
    private val context: Context,
    private val repository: JournalRepository,
    private val exportsDir: File,
    private val imageResizer: ImageResizer,
    private val mealLogDao: MealLogDao? = null,
    private val waterLogDao: WaterLogDao? = null,
    private val zoneId: ZoneId = ZoneId.systemDefault()
) {
    suspend fun execute(startDate: Long, endDate: Long): File =
        execute(
            profileIds = listOf(repository.currentProfileId()),
            startDate = startDate,
            endDate = endDate
        )

    suspend fun execute(
        profileIds: List<String>,
        startDate: Long,
        endDate: Long,
        profileNames: Map<String, String> = emptyMap()
    ): File {
        exportsDir.mkdirs()
        val pdfFile = File(exportsDir, "health_journal_report_${System.currentTimeMillis()}.pdf")
        val targetProfiles = profileIds.distinct().ifEmpty { listOf(repository.currentProfileId()) }

        val entriesByProfile = targetProfiles.associateWith { profileId ->
            repository.getAllEntriesInDateRange(profileId, startDate, endDate)
                .filter { it.isArchived != true }
                .sortedByDescending { it.timestamp }
        }

        val writer = PdfWriter(pdfFile)
        val pdf = PdfDocument(writer)
        val document = Document(pdf)

        try {
            val reportTitle = context.getString(R.string.pdf_report_title)
                ?.takeIf { it.isNotBlank() }
                ?: "Health Journal Report"
            document.add(
                Paragraph(reportTitle)
                    .setBold()
                    .setFontSize(24f)
                    .setTextAlignment(TextAlignment.CENTER)
            )

            // Date Range
            val sdf = SimpleDateFormat("MMM dd, yyyy", Locale.getDefault())
            document.add(
                Paragraph("Period: ${sdf.format(Date(startDate))} - ${sdf.format(Date(endDate))}")
                    .setTextAlignment(TextAlignment.CENTER)
                    .setMarginBottom(20f)
            )

            targetProfiles.forEach { profileId ->
                val profileName = profileNames[profileId]?.takeIf { it.isNotBlank() } ?: profileId
                val sectionTitle = context.getString(R.string.export_pdf_profile_section, profileName)
                    ?.takeIf { it.isNotBlank() }
                    ?: "Profile: $profileName"
                document.add(
                    Paragraph(sectionTitle)
                        .setBold()
                        .setFontSize(16f)
                        .setMarginTop(14f)
                )

                val entries = entriesByProfile[profileId].orEmpty()
                val mealsInRange = mealLogDao?.getAllForProfile(profileId)
                    ?.filter { it.deletedAt == null && it.timestamp in startDate..endDate }
                    .orEmpty()
                val waterInRange = waterLogDao?.getAllForProfile(profileId)
                    ?.filter { it.deletedAt == null && it.timestamp in startDate..endDate }
                    .orEmpty()
                val mealsByDate = mealsInRange.groupBy { it.localDate }
                val waterByDate = waterInRange.groupBy { it.localDate }
                val nutritionDates = (mealsByDate.keys + waterByDate.keys).distinct().sortedDescending()

                if (nutritionDates.isNotEmpty()) {
                    val summaryTitle = context.getString(R.string.export_pdf_nutrition_summary)
                        ?.takeIf { it.isNotBlank() }
                        ?: "Nutrition & Hydration Summary"
                    document.add(
                        Paragraph(summaryTitle)
                            .setBold()
                            .setFontSize(13f)
                            .setMarginTop(8f)
                    )
                    nutritionDates.forEach { date ->
                        val dayMeals = mealsByDate[date].orEmpty()
                        val dayWater = waterByDate[date].orEmpty()
                        val totalKcal = dayMeals.sumOf { it.kcal }.roundToInt()
                        val totalP = dayMeals.sumOf { it.proteinG }.roundToInt()
                        val totalC = dayMeals.sumOf { it.carbsG }.roundToInt()
                        val totalF = dayMeals.sumOf { it.fatG }.roundToInt()
                        val totalWaterMl = dayWater.sumOf { it.amountMl }
                        document.add(
                            Paragraph("$date: $totalKcal kcal (P ${totalP}g · C ${totalC}g · F ${totalF}g) · Water: $totalWaterMl ml")
                                .setBold()
                                .setFontSize(11f)
                        )
                        MealSlot.entries.forEach { slot ->
                            val slotMeals = dayMeals.filter { it.mealSlot == slot.name }
                            if (slotMeals.isNotEmpty()) {
                                val slotLabel = slot.name.lowercase().replaceFirstChar { it.uppercase() }
                                val slotKcal = slotMeals.sumOf { it.kcal }.roundToInt()
                                val names = slotMeals.joinToString(", ") { it.foodNameSnapshot }
                                document.add(
                                    Paragraph("  $slotLabel: $slotKcal kcal — $names")
                                        .setFontSize(10f)
                                        .setMarginLeft(12f)
                                )
                            }
                        }
                    }
                }

                if (entries.isEmpty() && nutritionDates.isEmpty()) {
                    val emptyText = context.getString(R.string.export_pdf_no_entries)
                        ?.takeIf { it.isNotBlank() }
                        ?: "No entries in selected period."
                    document.add(
                        Paragraph(emptyText)
                            .setItalic()
                            .setFontSize(11f)
                    )
                }

                entries.forEach { entry ->
                    // Entry Date Header
                    val entryDate = SimpleDateFormat("MMM dd, yyyy HH:mm", Locale.getDefault())
                        .format(Date(entry.timestamp))
                    document.add(
                        Paragraph(entryDate)
                            .setBold()
                            .setFontSize(14f)
                            .setMarginTop(10f)
                    )

                    // Entry Content
                    val plaintext = runCatching {
                        android.text.Html.fromHtml(
                            entry.description,
                            android.text.Html.FROM_HTML_MODE_LEGACY
                        )?.toString()
                    }.getOrNull() ?: entry.description.replace(Regex("<[^>]*>"), "")
                    document.add(
                        Paragraph(plaintext)
                            .setFontSize(11f)
                    )

                    // Metrics
                    val metrics = buildList {
                        if (entry.bp_systolic != null && entry.bp_diastolic != null) {
                            add("BP: ${entry.bp_systolic.toInt()}/${entry.bp_diastolic.toInt()} mmHg")
                        }
                        entry.heart_rate_avg?.let { add("HR: $it bpm") }
                        entry.blood_glucose_mmol?.let {
                            add("Glucose: ${UnitConverter.formatDouble(it)} mmol/L")
                        }
                        entry.body_temperature_c?.let {
                            add("Temp: ${UnitConverter.formatDouble(it)} °C")
                        }
                        entry.spo2_percent?.let { add("SpO2: $it %") }
                        entry.sleep_hours?.let { add("Sleep: ${UnitConverter.formatDouble(it.toDouble())}h") }
                    }.joinToString(" | ")
                    if (metrics.isNotEmpty()) {
                        document.add(
                            Paragraph(metrics)
                                .setItalic()
                                .setFontSize(10f)
                                .setFontColor(com.itextpdf.kernel.colors.ColorConstants.DARK_GRAY)
                        )
                    }

                    // Photos
                    entry.photo_urls?.forEach { photoUrl ->
                        val imageFile = imageResizer.downsampleImage(Uri.parse(photoUrl), 600)
                        if (imageFile != null) {
                            try {
                                val data = ImageDataFactory.create(imageFile.absolutePath)
                                val img = Image(data)
                                img.setMaxWidth(300f)
                                document.add(img)
                            } catch (e: Exception) {
                                e.printStackTrace()
                            } finally {
                                imageFile.delete()
                            }
                        }
                    }

                    // Separator line or spacing
                    document.add(Paragraph("\n").setFontSize(5f))
                }
            }
        } finally {
            document.close()
        }

        return pdfFile
    }
}
