package com.example.healthjournal.wear.ui.screens

import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.sp
import com.example.healthjournal.wear.BuildConfig
import com.example.healthjournal.wear.R
import com.example.healthjournal.wear.ui.components.WearActionChip
import com.example.healthjournal.wear.ui.components.WearAdaptiveList
import com.example.healthjournal.wear.ui.theme.WearColors

@Composable
fun WearAboutScreen(
    apkBuildLabel: String = BuildConfig.APK_BUILD_LABEL,
    versionName: String = BuildConfig.VERSION_NAME,
    versionCode: Int = BuildConfig.VERSION_CODE,
    buildTimestamp: String = BuildConfig.BUILD_TIMESTAMP,
    buildType: String = BuildConfig.BUILD_TYPE,
    onClose: () -> Unit = {}
) {
    WearAdaptiveList {
        item {
            BasicText(
                text = stringResource(R.string.app_name),
                style = TextStyle(
                    color = WearColors.TextPrimary,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.Bold,
                    textAlign = TextAlign.Center
                )
            )
        }
        item {
            BasicText(
                text = stringResource(R.string.wear_about_title),
                style = TextStyle(
                    color = WearColors.TextSecondary,
                    fontSize = 11.sp,
                    textAlign = TextAlign.Center
                )
            )
        }
        item {
            BasicText(
                text = stringResource(R.string.wear_about_apk_build, apkBuildLabel),
                style = TextStyle(
                    color = WearColors.Workouts,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold,
                    textAlign = TextAlign.Center
                ),
                modifier = Modifier.testTag("wear_about_apk_build")
            )
        }
        item {
            BasicText(
                text = stringResource(R.string.wear_about_version, versionName),
                style = TextStyle(
                    color = WearColors.TextPrimary,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold,
                    textAlign = TextAlign.Center
                ),
                modifier = Modifier.testTag("wear_about_version")
            )
        }
        item {
            BasicText(
                text = stringResource(R.string.wear_about_build_info, versionCode, buildTimestamp),
                style = TextStyle(
                    color = WearColors.TextSecondary,
                    fontSize = 11.sp,
                    textAlign = TextAlign.Center
                ),
                modifier = Modifier.testTag("wear_about_build_info")
            )
        }
        item {
            BasicText(
                text = stringResource(R.string.wear_about_build_type, buildType),
                style = TextStyle(
                    color = WearColors.TextSecondary,
                    fontSize = 11.sp,
                    textAlign = TextAlign.Center
                ),
                modifier = Modifier.testTag("wear_about_build_type")
            )
        }
        item {
            WearActionChip(
                label = stringResource(R.string.wear_about_close),
                accentColor = WearColors.TextSecondary,
                onClick = onClose,
                testTagValue = "wear_about_close"
            )
        }
    }
}
