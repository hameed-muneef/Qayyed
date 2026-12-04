package app.qayyid.database

/**
 * Where a write the database refused is reported.
 *
 * The repository turns that refusal into a result ([LedgerRepository.tx]), so nothing throws and nothing reaches the
 * caller's exception path; without this hook the reason would be a value nobody reads. The database module cannot call
 * the app's failure log itself, because the app module is the one that depends on this one, so the app sets this once at
 * startup. Null means nobody is listening: the refusal is still a result and the write still rolled back, and only the
 * log line is lost.
 */
object StorageRefusals {
    @Volatile
    var onRefusal: ((Throwable) -> Unit)? = null
}
