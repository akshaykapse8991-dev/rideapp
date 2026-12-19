package com.example.comms

import android.telecom.Call
import android.telecom.CallScreeningService
import com.example.RideModeApp

/**
 * CallScreeningService receives incoming call details when the user grants RideMode the
 * optional Caller ID / Call Screening role, feeding caller identity into RideCallManager
 * without forcing RideMode to replace the default Dialer app.
 */
class RideCallScreeningService : CallScreeningService() {
    override fun onScreenCall(callDetails: Call.Details) {
        val number = callDetails.handle?.schemeSpecificPart.orEmpty()
        val displayName = callDetails.callerDisplayName
        (application as? RideModeApp)?.rideCallManager?.onCallScreened(number, displayName)

        respondToCall(
            callDetails,
            CallResponse.Builder()
                .setDisallowCall(false)
                .setRejectCall(false)
                .setSilenceCall(false)
                .build()
        )
    }
}
