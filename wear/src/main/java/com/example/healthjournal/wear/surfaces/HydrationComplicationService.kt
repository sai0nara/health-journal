package com.example.healthjournal.wear.surfaces

import android.app.PendingIntent
import android.content.Intent
import androidx.wear.watchface.complications.data.ComplicationData
import androidx.wear.watchface.complications.data.ComplicationType
import androidx.wear.watchface.complications.data.PlainComplicationText
import androidx.wear.watchface.complications.data.RangedValueComplicationData
import androidx.wear.watchface.complications.data.ShortTextComplicationData
import androidx.wear.watchface.complications.datasource.ComplicationRequest
import androidx.wear.watchface.complications.datasource.SuspendingComplicationDataSourceService
import com.example.healthjournal.wear.R
import com.example.healthjournal.wear.WearMainActivity
import com.example.healthjournal.wear.navigation.WearRoutes

/** Watch Face Complication reporting daily hydration (`SHORT_TEXT` and `RANGED_VALUE`). */
class HydrationComplicationService : SuspendingComplicationDataSourceService() {

    override fun getPreviewData(type: ComplicationType): ComplicationData? =
        buildComplication(
            type = type,
            shortText = "750ml",
            value = 750f,
            max = 2_000f,
            description = getString(R.string.wear_complication_water_label),
            tapIntent = null
        )

    override suspend fun onComplicationRequest(request: ComplicationRequest): ComplicationData? {
        val summary = WearSurfaceSnapshotLoader.load(applicationContext)
        val intent = Intent(applicationContext, WearMainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
            putExtra(WearRoutes.EXTRA_START_DESTINATION, WearRoutes.WATER)
        }
        val tapIntent = PendingIntent.getActivity(
            applicationContext,
            REQUEST_CODE_WATER,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        return buildComplication(
            type = request.complicationType,
            shortText = if (summary.isPaired) summary.hydrationShortText else WearSurfaceDataFormatter.PLACEHOLDER_DASH,
            value = if (summary.isPaired) {
                summary.hydrationConsumedMl.toFloat().coerceIn(0f, summary.hydrationTargetMl.coerceAtLeast(1).toFloat())
            } else {
                0f
            },
            max = if (summary.isPaired) summary.hydrationTargetMl.coerceAtLeast(1).toFloat() else 1f,
            description = getString(R.string.wear_complication_water_label),
            tapIntent = tapIntent
        )
    }

    private fun buildComplication(
        type: ComplicationType,
        shortText: String,
        value: Float,
        max: Float,
        description: String,
        tapIntent: PendingIntent?
    ): ComplicationData? {
        val text = PlainComplicationText.Builder(shortText).build()
        val desc = PlainComplicationText.Builder(description).build()
        val title = PlainComplicationText.Builder(getString(R.string.wear_nav_water)).build()
        return when (type) {
            ComplicationType.SHORT_TEXT -> ShortTextComplicationData.Builder(text, desc)
                .setTitle(title)
                .setTapAction(tapIntent)
                .build()
            ComplicationType.RANGED_VALUE -> RangedValueComplicationData.Builder(value, 0f, max, desc)
                .setText(text)
                .setTitle(title)
                .setTapAction(tapIntent)
                .build()
            else -> null
        }
    }

    companion object {
        private const val REQUEST_CODE_WATER = 5101
    }
}
