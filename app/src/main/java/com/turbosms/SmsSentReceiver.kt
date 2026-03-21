package com.turbosms

import android.app.Activity
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.telephony.SmsManager

/**
 * Broadcast receiver for SMS sent status
 */
class SmsSentReceiver : BroadcastReceiver() {

    companion object {
        const val ACTION_SMS_SENT = "com.turbosms.SMS_SENT"
        const val EXTRA_SMS_ID = "sms_id"
        const val EXTRA_PHONE_NUMBER = "phone_number"
        const val EXTRA_SIM_SLOT = "sim_slot"
        const val EXTRA_PART_INDEX = "part_index"
        const val EXTRA_TOTAL_PARTS = "total_parts"

        // Callback interface
        var smsResultCallback: SmsResultCallback? = null
    }

    interface SmsResultCallback {
        fun onSmsSent(smsId: Int, phoneNumber: String, simSlot: Int, success: Boolean, errorMessage: String?)
        fun onSmsPartSent(smsId: Int, partIndex: Int, totalParts: Int, success: Boolean)
    }

    override fun onReceive(context: Context?, intent: Intent?) {
        if (intent?.action != ACTION_SMS_SENT) return

        val smsId = intent.getIntExtra(EXTRA_SMS_ID, -1)
        val phoneNumber = intent.getStringExtra(EXTRA_PHONE_NUMBER) ?: ""
        val simSlot = intent.getIntExtra(EXTRA_SIM_SLOT, 1)
        val partIndex = intent.getIntExtra(EXTRA_PART_INDEX, 0)
        val totalParts = intent.getIntExtra(EXTRA_TOTAL_PARTS, 1)

        val success: Boolean
        val errorMessage: String?

        when (resultCode) {
            Activity.RESULT_OK -> {
                success = true
                errorMessage = null
                android.util.Log.d("SmsSentReceiver", "✓ SMS sent successfully - ID: $smsId, Part: ${partIndex + 1}/$totalParts")
            }
            SmsManager.RESULT_ERROR_GENERIC_FAILURE -> {
                success = false
                errorMessage = "Generic failure"
                android.util.Log.e("SmsSentReceiver", "✗ SMS failed (Generic) - ID: $smsId")
            }
            SmsManager.RESULT_ERROR_NO_SERVICE -> {
                success = false
                errorMessage = "No service"
                android.util.Log.e("SmsSentReceiver", "✗ SMS failed (No Service) - ID: $smsId")
            }
            SmsManager.RESULT_ERROR_NULL_PDU -> {
                success = false
                errorMessage = "Null PDU"
                android.util.Log.e("SmsSentReceiver", "✗ SMS failed (Null PDU) - ID: $smsId")
            }
            SmsManager.RESULT_ERROR_RADIO_OFF -> {
                success = false
                errorMessage = "Radio off"
                android.util.Log.e("SmsSentReceiver", "✗ SMS failed (Radio Off) - ID: $smsId")
            }
            SmsManager.RESULT_ERROR_LIMIT_EXCEEDED -> {
                success = false
                errorMessage = "SMS limit exceeded"
                android.util.Log.e("SmsSentReceiver", "✗ SMS failed (Limit Exceeded) - ID: $smsId")
            }
            SmsManager.RESULT_ERROR_SHORT_CODE_NOT_ALLOWED -> {
                success = false
                errorMessage = "Short code not allowed"
                android.util.Log.e("SmsSentReceiver", "✗ SMS failed (Short Code Not Allowed) - ID: $smsId")
            }
            SmsManager.RESULT_ERROR_SHORT_CODE_NEVER_ALLOWED -> {
                success = false
                errorMessage = "Short code never allowed"
                android.util.Log.e("SmsSentReceiver", "✗ SMS failed (Short Code Never Allowed) - ID: $smsId")
            }
            else -> {
                success = false
                errorMessage = "Unknown error (code: $resultCode)"
                android.util.Log.e("SmsSentReceiver", "✗ SMS failed (Unknown: $resultCode) - ID: $smsId")
            }
        }

        // Notify callback
        if (totalParts > 1) {
            smsResultCallback?.onSmsPartSent(smsId, partIndex, totalParts, success)
        }

        // For last part or single part message, report final result
        if (partIndex == totalParts - 1 || totalParts == 1) {
            smsResultCallback?.onSmsSent(smsId, phoneNumber, simSlot, success, errorMessage)
        }
    }
}