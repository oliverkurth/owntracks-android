package org.owntracks.android.support

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.BatteryManager
import android.os.Build
import android.os.PowerManager
import android.provider.Settings
import android.telephony.TelephonyManager
import androidx.core.content.ContextCompat
import androidx.core.content.PackageManagerCompat
import androidx.core.content.UnusedAppRestrictionsConstants.DISABLED
import com.google.common.util.concurrent.ListenableFuture
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton
import org.owntracks.android.model.BatteryStatus
import org.owntracks.android.model.messages.MessageLocation
import org.owntracks.android.model.messages.MessageStatus
import timber.log.Timber

@Singleton
class DeviceMetricsProvider
@Inject
internal constructor(@param:ApplicationContext private val context: Context) {
  val batteryLevel: Int?
    get() {
      return context
          .registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
          ?.getIntExtra(BatteryManager.EXTRA_LEVEL, 0)
    }

  val batteryStatus: BatteryStatus
    get() {
      val intentFilter = IntentFilter(Intent.ACTION_BATTERY_CHANGED)
      val batteryStatus = context.registerReceiver(null, intentFilter)
      return when (batteryStatus?.getIntExtra(BatteryManager.EXTRA_STATUS, 0)) {
        BatteryManager.BATTERY_STATUS_FULL -> BatteryStatus.FULL
        BatteryManager.BATTERY_STATUS_CHARGING -> BatteryStatus.CHARGING
        BatteryManager.BATTERY_STATUS_DISCHARGING -> BatteryStatus.UNPLUGGED
        BatteryManager.BATTERY_STATUS_NOT_CHARGING -> BatteryStatus.UNKNOWN
        else -> BatteryStatus.UNKNOWN
      }
    }

  val connectionType: MessageLocation.ConnectionType
    get() {
      val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager

      return cm.run {
        try {
          cm.getNetworkCapabilities(cm.activeNetwork)?.run {
            if (hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)) {
              if (hasTransport(NetworkCapabilities.TRANSPORT_WIFI)) {
                MessageLocation.ConnectionType.WIFI
              } else {
                MessageLocation.ConnectionType.MOBILE
              }
            } else {
              MessageLocation.ConnectionType.OFFLINE
            }
          }
          // Android bug: https://issuetracker.google.com/issues/175055271
          // ConnectivityManager::getNetworkCapabilities apparently throws a SecurityException
        } catch (e: SecurityException) {
          Timber.e(e, "Exception fetching NetworkCapabilities")
          null
        }
      } ?: MessageLocation.ConnectionType.OFFLINE
    }

  /** Cellular signal quality as the radio reports it, independent of the active network. */
  data class CellSignal(
      /** Android's coarse bar level, 0 (none) to 4 (great). */
      val level: Int,
      /**
       * Signal strength in dBm of the strongest reported cell, if the radio provides one. Needs
       * Android 10 or later.
       */
      val dbm: Int?,
  )

  /** The radio still hands out cached values in airplane mode, so they mustn't be reported. */
  private val isAirplaneModeOn: Boolean
    get() =
        Settings.Global.getInt(context.contentResolver, Settings.Global.AIRPLANE_MODE_ON, 0) != 0

  /**
   * The current cellular signal, or null if it can't be read: airplane mode, no telephony hardware,
   * Android older than 9, or the platform refusing access. Note this says the radio link exists,
   * not that data flows over it.
   */
  val cellSignal: CellSignal?
    get() {
      if (Build.VERSION.SDK_INT < Build.VERSION_CODES.P || isAirplaneModeOn) return null
      return try {
        val telephonyManager =
            context.getSystemService(Context.TELEPHONY_SERVICE) as? TelephonyManager
        telephonyManager?.signalStrength?.let { signal ->
          CellSignal(
              signal.level,
              // getCellSignalStrengths() only exists from Android 10
              if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                signal.cellSignalStrengths.map { it.dbm }.filter { it != Int.MAX_VALUE }.maxOrNull()
              } else {
                null
              },
          )
        }
      } catch (e: SecurityException) {
        Timber.w(e, "Not allowed to read cellular signal strength")
        null
      }
    }

  /**
   * MCC+MNC of the network the phone is currently attached to (e.g. "310260"), which follows
   * roaming. Empty when there is no service; null in airplane mode, or if telephony is unavailable
   * or access is refused.
   */
  val cellOperator: String?
    get() {
      if (isAirplaneModeOn) return null
      return try {
        (context.getSystemService(Context.TELEPHONY_SERVICE) as? TelephonyManager)?.networkOperator
      } catch (e: SecurityException) {
        Timber.w(e, "Not allowed to read cellular network operator")
        null
      }
    }

  val powerSave: Int
    get() {
      val powerManager = context.getSystemService(Context.POWER_SERVICE) as PowerManager
      // return 0 if no power save
      return if (powerManager.isPowerSaveMode) {
        MessageStatus.STATUS_FAIL
      } else {
        MessageStatus.STATUS_PASS
      }
    }

  val batteryOptimizations: Int
    get() {
      // return 0 (STATUS_PASS) if no battery optimizations
      val powerManager = context.getSystemService(Context.POWER_SERVICE) as PowerManager
      return if (powerManager.isIgnoringBatteryOptimizations(context.packageName)) {
        MessageStatus.STATUS_PASS
      } else {
        MessageStatus.STATUS_FAIL
      }
    }

  val appHibernation: Int
    get() {
      val future: ListenableFuture<Int> =
          PackageManagerCompat.getUnusedAppRestrictionsStatus(context)
      // return 0 if no app hibernation
      return if (future.get() == DISABLED) {
        MessageStatus.STATUS_PASS
      } else {
        MessageStatus.STATUS_FAIL
      }
    }

  val locationPermission: Int
    get() {
      val resultBack =
          if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.ACCESS_BACKGROUND_LOCATION,
            )
          } else {
            PackageManager.PERMISSION_GRANTED
          }
      val resultFine =
          ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_FINE_LOCATION)
      val resultCoarse =
          ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_COARSE_LOCATION)
      /* create a response of:
      0 = Background location, fine precision
      -1 = Background location, coarse precision
      -2 = Foreground location, fine precision
      -3 = Foreground location, coarse precision
      -4 = Disabled
      */
      return (2 * resultBack + resultFine + resultCoarse)
    }
}
