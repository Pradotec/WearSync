package com.pradotec.wearsync.messages

import java.io.ByteArrayOutputStream
import java.text.Normalizer
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.time.format.DateTimeParseException

enum class NumberKind { MOBILE, HOME, WORK, OTHER }

data class PhoneNumber(val number: String, val kind: NumberKind = NumberKind.OTHER)

/** [names] holds each way iOS may write the name, [name] the one to show. Addresses are in order of preference. */
data class Contact(val names: Set<String>, val numbers: List<PhoneNumber>, val emails: List<String>, val name: String = "")

/** A call in the iPhone's history. [name] is blank for a number that is not a contact. */
data class RecentCall(val name: String, val number: String, val kind: Kind, val at: LocalDateTime?) {
    enum class Kind { MISSED, RECEIVED, MADE, UNKNOWN }
}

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
            .mapNotNull { it.numbers.firstOrNull()?.number ?: it.emails.firstOrNull() }
        return when (addresses.distinctBy(::addressKey).size) {
            0 -> Recipient.Unknown
            1 -> Recipient.Found(addresses.first())
            else -> Recipient.Ambiguous
        }
    }

    /** What to dial for a number as people write it: +33 (0)6 12 is +33 6 12. Null when nothing can be dialled. */
    fun dialable(number: String): String? {
        val text = clean(number)
        val digits = (if (text.startsWith('+')) text.replace("(0)", "") else text).filter { it in '0'..'9' }
        return if (digits.isEmpty()) null else if (text.startsWith('+')) "+$digits" else digits
    }

    fun parse(vcards: String): List<Contact> = cards(vcards).mapNotNull(::contact)

    /** Calls whose number is hidden cannot be returned, and are left out. */
    fun parseRecents(vcards: String): List<RecentCall> = cards(vcards).mapNotNull { card ->
        val number = card.firstOrNull { it.name == "TEL" }?.let { clean(unescape(it.value)) }.orEmpty()
        if (!NUMBER.matches(number) || dialable(number) == null) return@mapNotNull null
        val date = card.firstOrNull { it.name == "X-IRMC-CALL-DATETIME" }
        val types = date?.types.orEmpty()
        val kind = when {
            "MISSED" in types -> RecentCall.Kind.MISSED
            "RECEIVED" in types -> RecentCall.Kind.RECEIVED
            "DIALED" in types -> RecentCall.Kind.MADE
            else -> RecentCall.Kind.UNKNOWN
        }
        RecentCall(displayName(card).takeIf { it != number }.orEmpty(), number, kind, date?.value?.let(::dateTime))
    }

    private fun dateTime(value: String): LocalDateTime? = try {
        val local = LocalDateTime.parse(value.trim().removeSuffix("Z"), DATE_TIME)
        if (value.trim().endsWith("Z")) local.atOffset(ZoneOffset.UTC).atZoneSameInstant(ZoneId.systemDefault()).toLocalDateTime() else local
    } catch (_: DateTimeParseException) {
        null
    }

    private fun cards(vcards: String): List<List<Property>> {
        val cards = mutableListOf<List<Property>>()
        var card: MutableList<Property>? = null
        for (line in unfold(vcards)) {
            val property = Property.parse(line) ?: continue
            when {
                property.name == "BEGIN" -> card = mutableListOf()
                property.name == "END" -> {
                    card?.let(cards::add)
                    card = null
                }
                else -> card?.add(property)
            }
        }
        return cards
    }

    private fun contact(card: List<Property>): Contact? {
        val names = mutableSetOf<String>()
        card.filter { it.name == "FN" }.mapTo(names) { key(unescape(it.value)) }
        card.firstOrNull { it.name == "N" }?.let { property ->
            val (family, given) = nameParts(property)
            names += key("$given $family")
            names += key("$family $given")
        }
        names.remove("")
        val numbers = card.filter { it.name == "TEL" }
            .map { it to clean(unescape(it.value).removePrefix("tel:")) }
            .filter { (_, number) -> NUMBER.matches(number) }
            // Only a mobile or an iPhone is sure to receive messages.
            .sortedBy { (property, _) -> if (kind(property) == NumberKind.MOBILE) 0 else if ("PREF" in property.types) 1 else 2 }
            .map { (property, number) -> PhoneNumber(number, kind(property)) }.distinctBy { it.number }
        val emails = card.filter { it.name == "EMAIL" }.map { clean(unescape(it.value)) }.filter(EMAIL::matches).distinct()
        return if (names.isEmpty() || (numbers.isEmpty() && emails.isEmpty())) null else Contact(names, numbers, emails, displayName(card))
    }

    private fun displayName(card: List<Property>): String =
        card.firstOrNull { it.name == "FN" }?.let { clean(unescape(it.value)) }?.ifBlank { null }
            ?: card.firstOrNull { it.name == "N" }?.let { nameParts(it) }?.let { (family, given) -> clean("$given $family") }.orEmpty()

    private fun nameParts(property: Property): Pair<String, String> {
        val parts = property.value.split(Regex("(?<!\\\\);")).map(::unescape)
        return parts.getOrElse(0) { "" } to parts.getOrElse(1) { "" }
    }

    private fun kind(property: Property) = when {
        MOBILE.any(property.types::contains) -> NumberKind.MOBILE
        "HOME" in property.types -> NumberKind.HOME
        "WORK" in property.types -> NumberKind.WORK
        else -> NumberKind.OTHER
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
    private val DATE_TIME = DateTimeFormatter.ofPattern("yyyyMMdd'T'HHmmss")
    private const val QUOTED = "QUOTED-PRINTABLE"
    private val MOBILE = listOf("CELL", "IPHONE")
    private val INVISIBLE = Regex("\\p{Cf}")
    private val SPACES = Regex("[\\s\\u00A0\\u202F]+")
    private val EMAIL = Regex("[^\\s@:;<>]+@[^\\s@:;<>]+")
    private val NUMBER = Regex("\\+?[0-9 ().-]+")
}
