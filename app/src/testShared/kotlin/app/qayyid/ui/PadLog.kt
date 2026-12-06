package app.qayyid.ui

/**
 * One read of the PIN pad's own trace (log tag QAYYID_PIN), kept pure so the JVM test can pin its cases and the instrumented test uses the
 * very same code: no logcat, no device, text in and a verdict out.
 *
 * The pad logs "key accepted: digits held=N of L" when it takes a digit, then clears the digits the moment the last one arrives
 * ("entry complete: digits cleared"), so the trace's LAST count is 0 on a run that worked. A digit therefore counts as accepted only when
 * the acceptance line for that count is new since the tap.
 *
 * The trace is read with more than one command because logcat's answer can be odd on the emulator: the first attempt that returns
 * anything at all is the one used, and a failure says what each attempt returned.
 */
object PadLog {

    /** One read: the command exactly as run and what it returned, null when it was not run. */
    data class Attempt(val command: String, val text: String?) {
        val isEmpty: Boolean get() = text.isNullOrBlank()

        /** How this attempt is reported in a failure message: the command, then "not run", "empty", or the size of what came back. */
        fun describe(): String = command + ": " + when {
            text == null -> "not run"
            text.isBlank() -> "empty"
            else -> text.toByteArray(Charsets.UTF_8).size.toString() + " bytes"
        }
    }

    /**
     * [accepted]: the pad took the digit just tapped. [highestHeld]: the highest count anywhere in the trace, null when nothing was read.
     * [used]: the attempt the reading came from, null when no attempt returned anything.
     */
    data class Read(val accepted: Boolean, val highestHeld: Int?, val used: Attempt?)

    private val acceptedLine = Regex("""key accepted: digits held=(\d+) of \d+""")
    private val anyHeld = Regex("""digits held=(\d+)""")

    /** The first attempt that returned anything, or null when they all came back empty. */
    fun choose(first: Attempt, second: Attempt): Attempt? = listOf(first, second).firstOrNull { !it.isEmpty }

    /** What each attempt returned, for a failure message. */
    fun attempts(first: Attempt, second: Attempt): String = first.describe() + "; " + second.describe()

    /**
     * The window that belongs to the pad on screen: the last 200 lines of [text], and of those the part after the last
     * "pad entered composition". Empty when the text holds no composition line, so a caller can tell "nothing about a pad here".
     *
     * Both sides of a comparison go through this, which is the point: the logcat read hands over the whole buffer (over a thousand
     * lines, with every earlier PIN still in it) while the starting point can be a slice of it. Counting each side over a different
     * window let an earlier composition's "held=1" line answer for a tap that had not happened yet.
     */
    fun sincePad(text: String): String =
        text.lines().takeLast(200).joinToString("\n").substringAfterLast("pad entered composition", "")

    /**
     * @param expected the count the pad holds once it takes the digit just tapped (1 for the first digit).
     * @param from the trace as it stood just before that tap, in whatever shape the caller has it (whole buffer or a slice of it).
     *   An acceptance line already in it does not count: a wrong PIN clears the digits and the pad stays, so the earlier attempt's
     *   held=1..4 lines are still in the buffer and would otherwise answer for the retry's taps.
     */
    fun read(first: Attempt, second: Attempt, expected: Int, from: String): Read {
        val used = choose(first, second) ?: return Read(false, null, null)
        val now = sincePad(used.text!!)
        val base = sincePad(from)
        val highest = anyHeld.findAll(now).mapNotNull { it.groupValues[1].toIntOrNull() }.maxOrNull()
        fun acceptedFor(text: String) =
            acceptedLine.findAll(text).count { it.groupValues[1].toIntOrNull() == expected }
        return Read(acceptedFor(now) > acceptedFor(base), highest, used)
    }
}
