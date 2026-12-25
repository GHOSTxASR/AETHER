package app.aether.player

import android.content.Context
import android.content.ContextWrapper
import android.content.SharedPreferences
import org.junit.After
import org.junit.Before
import org.junit.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** What the widgets are told, and what they make of it when the app isn't running. */
class WidgetStateTest {

    private val song = WidgetState("a", "Song", "Artist", null, playing = true, hasNext = true)

    /** Preferences that outlive the process, as the phone's do. */
    private class Kept : SharedPreferences, SharedPreferences.Editor {
        val all = HashMap<String, Any?>()
        override fun getAll(): MutableMap<String, *> = all
        override fun getString(key: String, default: String?) = all[key] as String? ?: default
        override fun getBoolean(key: String, default: Boolean) = all[key] as Boolean? ?: default
        override fun getInt(key: String, default: Int) = default
        override fun getLong(key: String, default: Long) = default
        override fun getFloat(key: String, default: Float) = default
        override fun getStringSet(key: String, default: MutableSet<String>?) = default
        override fun contains(key: String) = key in all
        override fun edit(): SharedPreferences.Editor = this
        override fun registerOnSharedPreferenceChangeListener(l: SharedPreferences.OnSharedPreferenceChangeListener?) {}
        override fun unregisterOnSharedPreferenceChangeListener(l: SharedPreferences.OnSharedPreferenceChangeListener?) {}
        override fun putString(key: String, value: String?) = apply { all[key] = value }
        override fun putBoolean(key: String, value: Boolean) = apply { all[key] = value }
        override fun putInt(key: String, value: Int) = this
        override fun putLong(key: String, value: Long) = this
        override fun putFloat(key: String, value: Float) = this
        override fun putStringSet(key: String, value: MutableSet<String>?) = this
        override fun remove(key: String) = apply { all.remove(key) }
        override fun clear() = apply { all.clear() }
        override fun commit() = true
        override fun apply() {}
    }

    private val kept = Kept()
    private val context = object : ContextWrapper(null) {
        override fun getSharedPreferences(name: String, mode: Int): SharedPreferences = kept
    }

    @Before
    @After
    fun aNewProcess() {
        WidgetState.said = false
    }

    @Test
    fun aColdStartSaysNothingUntilTheQueueIsBack() {
        // The service's player starts empty: told at once, every widget went to "Nothing playing" and back.
        assertFalse(WidgetState.worthTelling(last = null, now = WidgetState.EMPTY, restored = false))
        assertTrue(WidgetState.worthTelling(last = null, now = song, restored = false))
        // With the queue put back, or found empty, an empty player is the truth.
        assertTrue(WidgetState.worthTelling(last = null, now = WidgetState.EMPTY, restored = true))
        assertTrue(WidgetState.worthTelling(last = song, now = WidgetState.EMPTY, restored = true))
        assertFalse(WidgetState.worthTelling(last = song, now = song, restored = true))
    }

    @Test
    fun aSongSaidToBePlayingIsNotBelievedOfAnotherProcess() {
        WidgetState.save(context, song)
        assertTrue(WidgetState.load(context).playing)
        // Updated, restarted or crashed mid-song: nothing said it had stopped.
        WidgetState.said = false
        val after = WidgetState.load(context)
        assertFalse(after.playing)
        assertEquals("a", after.id)
        assertEquals("Song", after.title)
        assertTrue(after.hasNext)
    }
}
