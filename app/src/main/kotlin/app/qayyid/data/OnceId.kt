package app.qayyid.data

/**
 * An identifier that is made once and then only read: this device's id inside a shared box. The id is what the other
 * phones in the box know this device by, so two readers racing at first use must not each make one and let the loser's
 * id be the one already written into a file someone else received.
 *
 * Read, and if there is nothing, take a lock, read again (another thread may have made it while waiting) and make it
 * once. [generate] is called at most once per process, and only when nothing is stored.
 */
object OnceId {
    fun get(read: () -> String?, save: (String) -> Unit, generate: () -> String): String {
        read()?.takeIf { it.isNotBlank() }?.let { return it }
        return synchronized(this) {
            read()?.takeIf { it.isNotBlank() } ?: generate().also(save)
        }
    }
}
