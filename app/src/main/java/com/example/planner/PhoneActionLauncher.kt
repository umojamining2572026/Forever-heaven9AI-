package com.example.planner

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import com.example.data.DailyAction
import com.example.data.DailyActionType

object PhoneActionLauncher {

    fun buildIntent(action: DailyAction): Intent? {
        val type = DailyActionType.fromWire(action.actionType)
        val messageBody = action.aiResult.ifBlank { action.details }.trim()
        val rawTarget = action.target.trim()

        return when (type) {
            DailyActionType.SMS_DRAFT -> {
                val sanitizedPhone = rawTarget.filter { it.isDigit() || it == '+' }
                val uri = if (sanitizedPhone.isNotBlank()) {
                    Uri.parse("smsto:$sanitizedPhone")
                } else {
                    Uri.parse("smsto:")
                }
                Intent(Intent.ACTION_SENDTO, uri).apply {
                    putExtra("sms_body", messageBody)
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
            }

            DailyActionType.WHATSAPP_DRAFT -> {
                val digits = rawTarget.filter { it.isDigit() }
                val encodedText = Uri.encode(messageBody)
                val waUri = if (digits.isNotBlank()) {
                    Uri.parse("https://wa.me/$digits?text=$encodedText")
                } else {
                    Uri.parse("https://api.whatsapp.com/send?text=$encodedText")
                }
                Intent(Intent.ACTION_VIEW, waUri).apply {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
            }

            DailyActionType.CALL_REMINDER -> {
                val sanitizedPhone = rawTarget.filter { it.isDigit() || it == '+' }
                if (sanitizedPhone.isBlank()) return null
                Intent(Intent.ACTION_DIAL, Uri.parse("tel:$sanitizedPhone")).apply {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
            }

            DailyActionType.OPEN_URL -> {
                val normalized = when {
                    rawTarget.startsWith("https://", ignoreCase = true) ||
                        rawTarget.startsWith("http://", ignoreCase = true) -> rawTarget
                    rawTarget.isNotBlank() && '.' in rawTarget -> "https://$rawTarget"
                    else -> return null
                }
                Intent(Intent.ACTION_VIEW, Uri.parse(normalized)).apply {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
            }

            DailyActionType.AI_TASK,
            DailyActionType.NOTE_REMINDER -> null
        }
    }

    fun launch(context: Context, action: DailyAction): Boolean {
        val intent = buildIntent(action) ?: return false
        return try {
            context.startActivity(intent)
            true
        } catch (_: ActivityNotFoundException) {
            false
        } catch (_: SecurityException) {
            false
        }
    }

    fun actionButtonLabel(actionType: String): String = when (DailyActionType.fromWire(actionType)) {
        DailyActionType.SMS_DRAFT -> "Fungura SMS"
        DailyActionType.WHATSAPP_DRAFT -> "Fungura WhatsApp"
        DailyActionType.CALL_REMINDER -> "Hamagara"
        DailyActionType.OPEN_URL -> "Fungura link"
        DailyActionType.AI_TASK -> "Kora na AI"
        DailyActionType.NOTE_REMINDER -> "Vyagenze neza"
    }
}
