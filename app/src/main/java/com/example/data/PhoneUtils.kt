package com.example.data

object PhoneUtils {
    fun normalizePhoneNumber(rawPhone: String): String {
        val cleaned = rawPhone.replace(Regex("[^\\d+]"), "")
        if (cleaned.isEmpty()) return ""
        val withPlus = if (cleaned.startsWith("+")) cleaned else "+$cleaned"
        return withPlus.take(20)
    }

    fun phoneToDirectoryKey(rawPhone: String): String {
        return rawPhone.replace(Regex("[^0-9]"), "").take(16)
    }

    fun isValidPhone(rawPhone: String): Boolean {
        val digits = phoneToDirectoryKey(rawPhone)
        return digits.length in 7..15
    }

    fun sanitizeSlug(raw: String, fallback: String = "module"): String {
        val slug = raw.lowercase()
            .replace(Regex("[^a-z0-9\\-_]+"), "-")
            .trim('-')
            .take(80)
        return slug.ifBlank { fallback }
    }
}
