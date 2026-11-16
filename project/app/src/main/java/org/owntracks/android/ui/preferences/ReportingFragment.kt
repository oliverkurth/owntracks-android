package org.owntracks.android.ui.preferences

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.res.stringResource
import androidx.core.content.ContextCompat
import dagger.hilt.android.AndroidEntryPoint
import javax.inject.Inject
import javax.inject.Named
import org.owntracks.android.R
import org.owntracks.android.preferences.Preferences
import timber.log.Timber

@AndroidEntryPoint
class ReportingFragment : ComposePreferenceFragment(R.string.preferencesReporting) {
  @Inject
  @Named("motionActivityRecognitionAvailable")
  @JvmField
  var motionActivityRecognitionAvailable: Boolean = false

  // Sending the motion activity is only switched on once the permission it needs is granted
  private val activityRecognitionPermissionRequest =
      registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        Timber.d("Activity recognition permission granted: $granted")
        if (granted) {
          preferences.sendMotionActivity = true
        }
      }

  @Composable
  override fun ScreenContent() {
    PreferenceColumn {
      SwitchPreference(
          preferences,
          Preferences::extendedData,
          R.string.preferencesPubExtendedData,
          R.string.preferencesPubExtendedDataSummary,
      )
      if (motionActivityRecognitionAvailable) {
        val sendMotionActivity by rememberPreference(preferences, Preferences::sendMotionActivity)
        SwitchPreference(
            title = stringResource(R.string.preferencesSendMotionActivity),
            summary = stringResource(R.string.preferencesSendMotionActivitySummary),
            checked = sendMotionActivity,
            onCheckedChange = { on ->
              if (on && needsActivityRecognitionPermission()) {
                activityRecognitionPermissionRequest.launch(
                    Manifest.permission.ACTIVITY_RECOGNITION,
                )
              } else {
                preferences.sendMotionActivity = on
              }
            },
        )
      }
      SwitchPreference(
          preferences,
          Preferences::publishLocationOnConnect,
          R.string.preferencesRepublishOnReconnect,
          R.string.preferencesRepublishOnReconnectSummary,
      )
    }
  }

  private fun needsActivityRecognitionPermission(): Boolean =
      Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q &&
          ContextCompat.checkSelfPermission(
              requireContext(),
              Manifest.permission.ACTIVITY_RECOGNITION,
          ) != PackageManager.PERMISSION_GRANTED
}
