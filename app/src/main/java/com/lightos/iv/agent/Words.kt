package com.lightos.iv.agent

import java.io.IOException

/** What the owner is asked before something that can't be taken back. */
data class Confirmation(val title: String, val body: String, val verb: String, val caution: String? = null)

/** What went wrong, and what to do. Never what the service itself wrote. */
object AgentErrors {
    const val EMPTY = "The assistant sent an empty reply. Try again."
    const val TOO_LONG = "The assistant couldn’t finish. Try a simpler request."

    fun message(e: Exception): String = when {
        e is LlmException && e.code == 401 -> "The service didn’t accept your API key. Check it in LightOS settings."
        e is LlmException && e.code == 403 ->
            "This account can’t use that service or model. Check both with your provider."
        e is LlmException && e.code == 404 -> "Couldn’t find that service or model. Check both in LightOS settings."
        e is LlmException && e.code == 429 -> "This service has reached a limit. Try again later or check your account."
        e is IOException -> "Couldn’t connect. Check your internet and the service address in LightOS settings."
        else -> "The assistant couldn’t finish. Try again."
    }
}

/** Phone numbers chosen by the assistant. The one shown is always the one used. */
object PhoneText {
    const val UNCHECKED = "LightOS can’t check whose number this is. Make sure it’s right."

    /**
     * Only what can be dialed, and at least one digit. Letters, look-alike digits and marks
     * that reorder text could make a number look like another.
     */
    fun isNumber(number: String): Boolean =
        number.length in 1..40 && number.any { it in '0'..'9' } && number.all { it in '0'..'9' || it in "+*#,; ().-" }

    /** Grouped for reading when it's plainly a phone number. Anything else is shown exactly. */
    fun readable(number: String): String {
        val digits = number.removePrefix("+")
        if (digits.isEmpty() || digits.any { it !in '0'..'9' }) return number
        return when {
            number.length == 7 && number == digits -> "${digits.take(3)} ${digits.drop(3)}"
            number.length == 10 && number == digits -> "${digits.take(3)} ${digits.substring(3, 6)} ${digits.drop(6)}"
            number.startsWith("+1") && digits.length == 11 ->
                "+1 ${digits.substring(1, 4)} ${digits.substring(4, 7)} ${digits.drop(7)}"
            else -> number
        }
    }
}
