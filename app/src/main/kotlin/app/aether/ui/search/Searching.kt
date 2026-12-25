package app.aether.ui.search

import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.setValue

/** What Discover is showing. */
internal enum class Face {
    /** The page itself: the covers, its name, what there is to find. */
    Front,

    /** The field open with nothing in it: what was looked for before. */
    Recent,

    /** Words being typed: what they could be. */
    Typing,

    /** What a search found. */
    Results,
}

/**
 * Where a search stands. The field is either open (being typed in) or not, and the page may hold one
 * search's results; everything Discover shows follows from those two and from what's typed.
 *
 * There is one way back, however it's asked for (the key in the corner, Android's gesture), and it undoes
 * one step: an open field closes, and the results it was opened over come back with their words; from
 * results, the page itself. Nothing else throws away what was typed: opening an album among the
 * suggestions, letting the keyboard go or changing rooms all leave it as it was.
 */
@Stable
internal class Searching(text: String = "", looked: String? = null, filter: String? = null, open: Boolean = false) {
    /** What's in the field, as it's typed. */
    var text by mutableStateOf(text)
        private set

    /** The search whose results the page holds. */
    var looked by mutableStateOf(looked)
        private set

    /** The catalogue's own filter chosen for them, by its name; null for everything. */
    var filter by mutableStateOf(filter)
        private set

    var open by mutableStateOf(open)
        private set

    /** What's typed, as it would be looked for. */
    val words: String get() = text.trim()

    val face: Face
        get() = when {
            open && words.isEmpty() -> Face.Recent
            open && words != looked -> Face.Typing
            looked != null -> Face.Results
            else -> Face.Front
        }

    /** Whether going back from here lands on the page itself, rather than on the results beneath the field. */
    val backToFront: Boolean get() = !open || looked == null

    fun open() { open = true }

    fun type(to: String) {
        text = to
        open = true
    }

    /**
     * The field has been let go of (the keyboard put away, the room left): with no new words in it, it
     * closes. Words typed and not yet looked for keep it open.
     */
    fun letGo() { if (open && (words.isEmpty() || words == looked)) back() }

    /** Looks for [what]: its results come on, whole, and the field closes. False when there's nothing to look for. */
    fun look(what: String = text): Boolean {
        val wanted = what.trim()
        if (wanted.isEmpty()) return false
        if (looked != wanted) filter = null
        text = wanted
        looked = wanted
        open = false
        return true
    }

    /** Shows only what the filter called [label] keeps; chosen again, everything. */
    fun choose(label: String) { filter = if (filter == label) null else label }

    /** One step back. False from the page itself, which has nowhere of its own to go back to. */
    fun back(): Boolean = when {
        open -> {
            open = false
            text = looked.orEmpty()
            true
        }
        looked != null -> {
            looked = null
            filter = null
            text = ""
            true
        }
        else -> false
    }

    companion object {
        val Saver: Saver<Searching, Any> = listSaver(
            save = { listOf(it.text, it.looked, it.filter, it.open) },
            restore = { Searching(it[0] as String, it[1] as String?, it[2] as String?, it[3] as Boolean) },
        )
    }
}

/** A line under the field while words are typed: something to look for, and whether it was looked for before. */
internal data class Line(val words: String, val before: Boolean)

/**
 * What's offered under the field for [typed]: the words themselves, there with the letter that made them
 * (nothing waits for the catalogue's answer); then what was looked for before that begins the same way;
 * then the catalogue's own guesses, up to [most] lines in all. Each is said once, whatever its capitals.
 */
internal fun lines(typed: String, before: List<String>, guesses: List<String>, most: Int): List<Line> {
    if (typed.isEmpty()) return emptyList()
    val said = HashSet<String>()
    fun new(words: String) = said.add(words.trim().lowercase())
    val out = ArrayList<Line>()
    new(typed)
    out += Line(typed, before = before.any { it.equals(typed, ignoreCase = true) })
    for (b in before) if (out.size <= BeforeAtMost && b.startsWith(typed, ignoreCase = true) && new(b)) out += Line(b, before = true)
    for (g in guesses) if (out.size < most && new(g)) out += Line(g, before = before.any { it.equals(g, ignoreCase = true) })
    return out
}

/** How many earlier searches lead the catalogue's guesses. */
private const val BeforeAtMost = 2
