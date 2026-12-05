package com.cardsense.core.parse

/** Which SMS senders are read. "Banque Misr", "BanqueMisr" and "BANQUE MISR" are the same sender. */
object Senders {
    const val DEFAULT = "Banque Misr"

    fun key(sender: String): String = sender.lowercase().filter { it.isLetterOrDigit() }

    /** [allowed] is a comma-separated list as typed in Settings. An empty list allows nothing. */
    fun isAllowed(sender: String?, allowed: String): Boolean {
        val s = sender?.let(::key)?.takeIf { it.isNotEmpty() } ?: return false
        return allowed.split(',').map { key(it) }.filter { it.isNotEmpty() }.any { it == s }
    }
}
