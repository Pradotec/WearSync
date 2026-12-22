package com.pradotec.wearsync.messages

import java.io.ByteArrayOutputStream
import java.text.Normalizer

/** [names] holds each way iOS may write the name. Addresses are in order of preference. */
data class Contact(val names: Set<String>, val phones: List<String>, val emails: List<String>)

sealed interface Recipient {
    data class Found(val address: String) : Recipient
    data object Unknown : Recipient
    /** Several people have this name: guessing could send the message to the wrong one. */
    data object Ambiguous : Recipient
}

object Contacts {
    /** iOS shows the number or address itself for a sender who is not a contact. */
    fun addressIn(sender: String): String? {
        val text = clean(sender)
        return when {
            EMAIL.matches(text) -> text
            NUMBER.matches(text) && text.count(Char::isDigit) >= 3 -> text
            else -> null
        }
    }

    fun find(sender: String, contacts: List<Contact>): Recipient {
        val name = key(sender)
        val addresses = contacts.filter { name.isNotEmpty() && name in it.names }
            .mapNotNull { it.phones.firstOrNull() ?: it.emails.firstOrNull() }
        return when (addresses.distinctBy(::addressKey).size) {
            0 -> Recipient.Unknown
            1 -> Recipient.Found(addresses.first())
            else -> Recipient.Ambiguous
        }
    }

    fun parse(vcards: String): List<Contact> {
        val contacts = mutableListOf<Contact>()
        var card: MutableList<Property>? = null
        for (line in unfold(vcards)) {
            val property = Property.parse(line) ?: continue
            when {
                property.name == "BEGIN" -> card = mutableListOf()
                property.name == "END" -> {
                    card?.let(::contact)?.let(contacts::add)
                    card = null
                }
                else -> card?.add(property)
            }
        }
        return contacts
    }

    private fun contact(card: List<Property>): Contact? {
        val names = mutableSetOf<String>()
        card.filter { it.name == "FN" }.mapTo(names) { key(unescape(it.value)) }
        card.firstOrNull { it.name == "N" }?.let { property ->
            val parts = property.value.split(Regex("(?<!\\\\);")).map(::unescape)
            val family = parts.getOrElse(0) { "" }
            val given = parts.getOrElse(1) { "" }
            names += key("$given $family")
            names += key("$family $given")
        }
        names.remove("")
        val phones = card.filter { it.name == "TEL" }
            .map { it to clean(unescape(it.value).removePrefix("tel:")) }
            .filter { (_, number) -> NUMBER.matches(number) }
            // Only a mobile or an iPhone is sure to receive messages.
            .sortedBy { (property, _) -> if (MOBILE.any(property.types::contains)) 0 else if ("PREF" in property.types) 1 else 2 }
            .map { it.second }.distinct()
        val emails = card.filter { it.name == "EMAIL" }.map { clean(unescape(it.value)) }.filter(EMAIL::matches).distinct()
        return if (names.isEmpty() || (phones.isEmpty() && emails.isEmpty())) null else Contact(names, phones, emails)
    }

    private class Property(val name: String, val types: Set<String>, val value: String) {
        companion object {
            fun parse(line: String): Property? {
                val colon = line.indexOf(':').takeIf { it > 0 } ?: return null
                val head = line.substring(0, colon).uppercase().split(';')
                val parameters = head.drop(1).flatMap { it.substringAfter('=').split(',') }.map { it.trim('"') }.toSet()
                val raw = line.substring(colon + 1)
                // "item1.TEL" names a group, which does not matter here.
                return Property(head[0].substringAfterLast('.'), parameters, if (QUOTED in parameters) decodeQuoted(raw) else raw)
            }
        }
    }

    /** Joins the lines that a vCard cuts for length. */
    private fun unfold(text: String): List<String> {
        val lines = mutableListOf<String>()
        for (line in text.lineSequence()) {
            val previous = lines.lastOrNull()
            when {
                previous != null && (line.startsWith(' ') || line.startsWith('\t')) -> lines[lines.size - 1] = previous + line.substring(1)
                previous != null && previous.endsWith('=') && previous.substringBefore(':').uppercase().contains(QUOTED) ->
                    lines[lines.size - 1] = previous.dropLast(1) + line
                else -> lines += line
            }
        }
        return lines
    }

    private fun decodeQuoted(value: String): String {
        val out = ByteArrayOutputStream()
        var at = 0
        while (at < value.length) {
            val byte = if (value[at] == '=' && at + 2 < value.length) value.substring(at + 1, at + 3).toIntOrNull(16) else null
            if (byte != null) {
                out.write(byte)
                at += 3
            } else {
                val point = value.codePointAt(at)
                out.write(String(Character.toChars(point)).toByteArray())
                at += Character.charCount(point)
            }
        }
        return out.toString(Charsets.UTF_8)
    }

    private fun unescape(value: String) = ESCAPED.replace(value) { match ->
        match.groupValues[1].let { if (it.equals("n", ignoreCase = true)) " " else it }
    }

    /** Without the invisible direction marks iOS puts around names, and with plain spaces. */
    private fun clean(text: String) = text.replace(INVISIBLE, "").replace(SPACES, " ").trim()

    private fun key(name: String) = Normalizer.normalize(clean(name), Normalizer.Form.NFC).lowercase()

    /** +33 6 12 34 56 78 and 06 12 34 56 78 are one number. */
    private fun addressKey(address: String) =
        if ('@' in address) address.lowercase() else address.filter(Char::isDigit).takeLast(9)

    private val ESCAPED = Regex("\\\\(.)")
    private const val QUOTED = "QUOTED-PRINTABLE"
    private val MOBILE = listOf("CELL", "IPHONE")
    private val INVISIBLE = Regex("\\p{Cf}")
    private val SPACES = Regex("[\\s\\u00A0\\u202F]+")
    private val EMAIL = Regex("[^\\s@:;<>]+@[^\\s@:;<>]+")
    private val NUMBER = Regex("\\+?[0-9 ().-]+")
}
