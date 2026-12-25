package app.aether.core.model

/**
 * Where a name's own words end and what's said of it in brackets begins: "Touch the Sky (feat. Lupe Fiasco)",
 * "Impulsive [Remix] (feat. Jordan Adetunji)". Only brackets that close the name count, and never the whole of
 * it: "(What's the Story) Morning Glory?" is all name, and so is "(Interlude)". The name's length when there's
 * nothing of the kind.
 */
fun String.tailStart(): Int {
    var end = trimEnd().length
    var start = length
    while (end > 0 && (this[end - 1] == ')' || this[end - 1] == ']')) {
        val open = if (this[end - 1] == ')') '(' else '['
        val close = this[end - 1]
        var depth = 0
        var i = end - 1
        while (i >= 0) {
            if (this[i] == close) depth++ else if (this[i] == open && --depth == 0) break
            i--
        }
        if (i <= 0) break
        val before = substring(0, i).trimEnd().length
        if (before == 0) break
        start = i
        end = before
    }
    return start
}

/** A name without what's said of it in brackets ([tailStart]): for a heading, where the song itself is meant. */
fun String.withoutTail(): String = substring(0, tailStart()).trimEnd()

/**
 * [this] as AETHER sets it: without emoji. The catalogue's names are written by anyone, and a pair of
 * kissing faces on a playlist's title isn't the page's voice. Only what's shown changes: the name
 * itself, and what's sent to the phone's media controls, stay as they are. A name that's nothing but
 * emoji stays as it is. Music notes aren't emoji here, and neither are the joiners other scripts need.
 */
fun String.withoutEmoji(): String {
    var i = 0
    var found = false
    while (i < length) {
        val c = codePointAt(i)
        if (isEmoji(c)) {
            found = true
            break
        }
        i += Character.charCount(c)
    }
    if (!found) return this

    val out = StringBuilder(length)
    var afterEmoji = false
    i = 0
    while (i < length) {
        val c = codePointAt(i)
        val width = Character.charCount(c)
        val next = if (i + width < length) codePointAt(i + width) else 0
        when {
            isEmoji(c) -> afterEmoji = true
            // The joiner inside a family of emoji goes with them.
            c == ZeroWidthJoiner && (afterEmoji || isEmoji(next)) -> Unit
            else -> {
                out.appendCodePoint(c)
                afterEmoji = false
            }
        }
        i += width
    }
    val cleaned = out.toString().replace(Runs, " ").trim()
    return cleaned.ifEmpty { this }
}

private const val ZeroWidthJoiner = 0x200D
private val Runs = Regex("\\s{2,}")

private fun isEmoji(c: Int): Boolean = when (c) {
    in 0x1F000..0x1FAFF -> true
    in 0x2669..0x266F -> false // music notes, which belong
    in 0x2600..0x27BF -> true
    in 0x2B00..0x2BFF -> true
    0xFE0E, 0xFE0F, 0x20E3 -> true
    in 0xE0020..0xE007F -> true
    else -> false
}
