package app.qayyid.data

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

/**
 * The exchange rates the person typed, for this session only.
 *
 * Exchange rates change, so none are stored: no pref, no column, no row, and nothing here is ever written to the book.
 * Opening the sheet asks for them fresh; turning the view off or ending the process clears them. Compose state, because
 * every screen that draws an equivalent reads it during composition.
 */
object SessionRates {
    var base by mutableStateOf<String?>(null)
    var rates by mutableStateOf<Map<String, Long>>(emptyMap())

    /**
     * When each rate in this session was typed, so an estimate can say which day's rate it used instead of presenting a figure as if
     * it needed no rate at all. Nothing is persisted: it goes with [rates] when the view is cleared.
     */
    var rateDates by mutableStateOf<Map<String, String>>(emptyMap())

    fun putRate(code: String, scaled: Long, dateIso: String = LocalClock.today().toString()) {
        val c = code.trim().uppercase()
        rates = rates + (c to scaled)
        rateDates = rateDates + (c to dateIso)
    }

    fun removeRate(code: String) {
        val c = code.trim().uppercase()
        rates = rates - c
        rateDates = rateDates - c
    }

    fun clear() { base = null; rates = emptyMap(); rateDates = emptyMap() }

    /** Cancelling keeps what was typed while the view is on; with nothing confirmed there is no view to keep it for. */
    fun cancel() { if (base == null) clear() }
}
