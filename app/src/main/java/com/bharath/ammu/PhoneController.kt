package com.bharath.ammu

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.CallLog
import android.provider.ContactsContract
import android.telecom.TelecomManager
import androidx.core.content.ContextCompat
import java.util.Locale

class PhoneController(private val context: Context) {

    data class CallResult(val ok: Boolean, val spokenMessage: String)
    data class ContactMatch(val name: String, val number: String)

    fun hasCallPermission(): Boolean =
        ContextCompat.checkSelfPermission(context, Manifest.permission.CALL_PHONE) == PackageManager.PERMISSION_GRANTED

    fun hasContactsPermission(): Boolean =
        ContextCompat.checkSelfPermission(context, Manifest.permission.READ_CONTACTS) == PackageManager.PERMISSION_GRANTED

    fun hasCallLogPermission(): Boolean =
        ContextCompat.checkSelfPermission(context, Manifest.permission.READ_CALL_LOG) == PackageManager.PERMISSION_GRANTED

    fun hasAnswerCallPermission(): Boolean =
        ContextCompat.checkSelfPermission(context, Manifest.permission.ANSWER_PHONE_CALLS) == PackageManager.PERMISSION_GRANTED

    fun callContactOrNumber(rawQuery: String): CallResult {
        val cleaned = rawQuery.trim()
        if (cleaned.isEmpty()) return CallResult(false, "Please say a name or number to call.")

        val digitsOnly = cleaned.filter { it.isDigit() || it == '+' }
        val isPhoneNumber = digitsOnly.count { it.isDigit() } >= 5 &&
            cleaned.all { it.isDigit() || it == '+' || it == ' ' || it == '-' || it == '(' || it == ')' }

        if (isPhoneNumber) return placeCall(digitsOnly, digitsOnly)

        if (!hasContactsPermission()) {
            if (hasCallLogPermission()) {
                findInCallLogByName(cleaned)?.let { return placeCall(it.number, it.name) }
            }
            return CallResult(false, "Please allow Contacts permission so I can call $cleaned.")
        }

        val match = findBestContact(cleaned)
            ?: if (hasCallLogPermission()) findInCallLogByName(cleaned) else null

        if (match == null) return CallResult(false, "I could not find $cleaned in your contacts.")
        return placeCall(match.number, match.name)
    }

    @SuppressLint("MissingPermission")
    fun callLast(filterType: String): CallResult {
        if (!hasCallLogPermission()) return CallResult(false, "Please allow Call Log permission to redial.")
        val first = queryCallLog(filterType, limit = 1).firstOrNull()
            ?: return CallResult(false, "No $filterType call found in your call list.")
        return placeCall(first.second, first.first)
    }

    @SuppressLint("MissingPermission")
    fun readCallLogSummary(filterType: String, limit: Int = 5): CallResult {
        if (!hasCallLogPermission()) return CallResult(false, "Please allow Call Log permission to read your call list.")
        val entries = queryCallLog(filterType, limit)
        if (entries.isEmpty()) return CallResult(true, "No $filterType calls in your call list.")
        val label = when (filterType) {
            "missed" -> "missed"
            "incoming" -> "incoming"
            "outgoing" -> "outgoing"
            else -> "recent"
        }
        val names = entries.joinToString(", ") { it.first }
        return CallResult(true, "Last ${entries.size} $label calls: $names.")
    }

    fun openCallLog(): CallResult {
        return try {
            val intent = Intent(Intent.ACTION_VIEW).apply {
                type = CallLog.Calls.CONTENT_TYPE
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(intent)
            CallResult(true, "Opening your call list.")
        } catch (_: Exception) {
            val fallback = Intent(Intent.ACTION_DIAL).apply { addFlags(Intent.FLAG_ACTIVITY_NEW_TASK) }
            runCatching { context.startActivity(fallback) }
            CallResult(true, "Opening dialer.")
        }
    }

    @SuppressLint("MissingPermission")
    fun answerCall(): CallResult {
        if (!hasAnswerCallPermission()) return CallResult(false, "Please allow Phone Call permission to answer calls.")
        return try {
            val tm = context.getSystemService(Context.TELECOM_SERVICE) as TelecomManager
            tm.acceptRingingCall()
            CallResult(true, "Answering call.")
        } catch (_: Exception) {
            CallResult(false, "Could not answer call right now.")
        }
    }

    @SuppressLint("MissingPermission")
    fun endCall(): CallResult {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.P) {
            return CallResult(false, "Ending calls requires Android 9 or newer.")
        }
        if (!hasAnswerCallPermission()) return CallResult(false, "Please allow Phone Call permission to end calls.")
        return try {
            val tm = context.getSystemService(Context.TELECOM_SERVICE) as TelecomManager
            val ok = tm.endCall()
            CallResult(ok, if (ok) "Call ended." else "No active call to end.")
        } catch (_: Exception) {
            CallResult(false, "Could not end call right now.")
        }
    }

    private fun placeCall(number: String, displayName: String): CallResult {
        val uri = Uri.parse("tel:${Uri.encode(number)}")
        val action = if (hasCallPermission()) Intent.ACTION_CALL else Intent.ACTION_DIAL
        return try {
            val intent = Intent(action, uri).apply { addFlags(Intent.FLAG_ACTIVITY_NEW_TASK) }
            context.startActivity(intent)
            JarvisMemory(context).recordLastCalled(displayName, number)
            val msg = if (action == Intent.ACTION_CALL) "Calling $displayName"
            else "Dialing $displayName. Allow Phone permission for direct calling."
            CallResult(true, msg)
        } catch (_: Exception) {
            CallResult(false, "Could not place call to $displayName.")
        }
    }

    @SuppressLint("MissingPermission")
    private fun findBestContact(query: String): ContactMatch? {
        val q = query.lowercase(Locale.getDefault()).trim()
        val qTokens = q.split(Regex("\\s+")).filter { it.isNotEmpty() }
        var best: ContactMatch? = null
        var bestScore = 0
        val projection = arrayOf(
            ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME,
            ContactsContract.CommonDataKinds.Phone.NUMBER
        )
        runCatching {
            context.contentResolver.query(
                ContactsContract.CommonDataKinds.Phone.CONTENT_URI,
                projection, null, null, null
            )?.use { cursor ->
                val nameIdx = cursor.getColumnIndex(ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME)
                val numIdx = cursor.getColumnIndex(ContactsContract.CommonDataKinds.Phone.NUMBER)
                while (cursor.moveToNext()) {
                    val name = cursor.getString(nameIdx)?.trim().orEmpty()
                    val num = cursor.getString(numIdx)?.trim().orEmpty()
                    if (name.isEmpty() || num.isEmpty()) continue
                    val low = name.lowercase(Locale.getDefault())
                    val score = when {
                        low == q -> 100
                        low.startsWith(q) -> 80
                        low.contains(q) -> 65
                        q.contains(low) && low.length >= 3 -> 55
                        qTokens.isNotEmpty() && qTokens.all { low.contains(it) } -> 70
                        else -> {
                            val hits = qTokens.count { it.length >= 2 && low.contains(it) }
                            if (hits > 0) hits * 20 else 0
                        }
                    }
                    if (score > bestScore) {
                        bestScore = score
                        best = ContactMatch(name, num)
                    }
                }
            }
        }
        return if (bestScore >= 20) best else null
    }

    @SuppressLint("MissingPermission")
    private fun findInCallLogByName(query: String): ContactMatch? {
        val q = query.lowercase(Locale.getDefault()).trim()
        val projection = arrayOf(CallLog.Calls.CACHED_NAME, CallLog.Calls.NUMBER)
        runCatching {
            context.contentResolver.query(
                CallLog.Calls.CONTENT_URI,
                projection, null, null, "${CallLog.Calls.DATE} DESC"
            )?.use { cursor ->
                val nameIdx = cursor.getColumnIndex(CallLog.Calls.CACHED_NAME)
                val numIdx = cursor.getColumnIndex(CallLog.Calls.NUMBER)
                var count = 0
                while (cursor.moveToNext() && count < 100) {
                    count++
                    val name = cursor.getString(nameIdx)?.trim().orEmpty()
                    val num = cursor.getString(numIdx)?.trim().orEmpty()
                    if (num.isEmpty()) continue
                    if (name.isNotEmpty() && name.lowercase(Locale.getDefault()).contains(q)) {
                        return ContactMatch(name, num)
                    }
                }
            }
        }
        return null
    }

    @SuppressLint("MissingPermission")
    private fun queryCallLog(filterType: String, limit: Int): List<Pair<String, String>> {
        val out = mutableListOf<Pair<String, String>>()
        val typeCode = when (filterType) {
            "missed" -> CallLog.Calls.MISSED_TYPE
            "incoming" -> CallLog.Calls.INCOMING_TYPE
            "outgoing" -> CallLog.Calls.OUTGOING_TYPE
            else -> null
        }
        val selection = if (typeCode != null) "${CallLog.Calls.TYPE} = ?" else null
        val selectionArgs = if (typeCode != null) arrayOf(typeCode.toString()) else null
        val projection = arrayOf(CallLog.Calls.CACHED_NAME, CallLog.Calls.NUMBER)

        runCatching {
            context.contentResolver.query(
                CallLog.Calls.CONTENT_URI,
                projection, selection, selectionArgs, "${CallLog.Calls.DATE} DESC"
            )?.use { cursor ->
                val nameIdx = cursor.getColumnIndex(CallLog.Calls.CACHED_NAME)
                val numIdx = cursor.getColumnIndex(CallLog.Calls.NUMBER)
                while (cursor.moveToNext() && out.size < limit) {
                    val num = cursor.getString(numIdx)?.trim().orEmpty()
                    if (num.isEmpty()) continue
                    val name = cursor.getString(nameIdx)?.trim().orEmpty().ifEmpty { num }
                    out.add(name to num)
                }
            }
        }
        return out
    }
}
