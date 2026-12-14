package app.qayyid.data

import android.content.Context
import android.net.Uri
import app.qayyid.database.LedgerRepository
import app.qayyid.domain.SharedBox
import java.time.LocalDate
import java.time.ZoneId
import kotlin.random.Random

/**
 * Where the box identity lives: the box this book belongs to and who this phone is inside it. Prefs in the app, a plain
 * object in tests, so the controller can be tested without a phone.
 */
interface BoxIdentity {
    var boxId: String?
    var boxName: String
    val deviceId: String
    val deviceName: String
    /** Records that a file arrived from [deviceId], called [name], on [date]. Only what arrived here. */
    fun memberSeen(deviceId: String, name: String, date: String) {}
}

/**
 * The box identity a restore should adopt: the restored book's own box, but only on a phone that has no box of its own.
 *
 * The box rows travel in the backup; the identity is this phone's settings and does not. A phone set up fresh therefore restored a
 * book full of box rows and still said "not in a box", and nothing could be imported into it. A phone already in a box keeps its
 * own: the restore must not move it into the restored book's box behind its back (Fateh's defect 7, 13 Dec 2026).
 */
fun boxIdentityToAdopt(current: String?, boxes: List<Pair<String, String>>): Pair<String, String>? =
    if (current != null) null else boxes.singleOrNull()

/** The box identity as this app keeps it: in prefs, which also survives a database restore. */
class PrefsBoxIdentity(private val p: Prefs) : BoxIdentity {
    override var boxId: String? get() = p.boxId; set(v) { p.boxId = v }
    override var boxName: String get() = p.boxName; set(v) { p.boxName = v }
    override val deviceId: String get() = p.boxDeviceId
    override val deviceName: String get() = p.boxDeviceName
    override fun memberSeen(deviceId: String, name: String, date: String) = p.boxMemberSeen(deviceId, name, date)
}

/**
 * The shared box as the screens use it: create it, join one, send a day, take a file in.
 *
 * The box's id is the code the merchant sends to the others, so there is one thing to copy and nothing to match up
 * afterwards. The code is read out loud and typed by hand, so it has no 0/O or 1/I in it: a merchant reading a code to
 * his partner on the phone must not be able to give him a code that does not exist.
 */
class SharedBoxController(
    private val ctx: Context,
    private val store: Store,
    private val id: BoxIdentity,
    /** The mode this controller may act for. The shared box belongs to the business book only (Hameed's rule), so a personal
     *  controller cannot even be built: the check is in the constructor, not in a caller, so no screen or receiver can forget it. */
    private val mode: Mode,
    private val zone: ZoneId = ZoneId.systemDefault(),
    private val random: Random = Random.Default,
) {
    init {
        require(mode == Mode.BUSINESS) { "the shared box belongs to the business mode only" }
        // Checked on the STORE, not on the argument: a caller that passes the personal store with Mode.BUSINESS passes the line above and
        // would write box rows into the personal book.
        require(store.mode == Mode.BUSINESS) { "the shared box cannot be built on the " + store.mode.key + " book's store" }
    }
    companion object {
        /** No 0, 1, I or O: the characters a person misreads or mistypes. */
        const val ALPHABET = "23456789ABCDEFGHJKLMNPQRSTUVWXYZ"
        const val CODE_LENGTH = 8
        /** How many past days the unsent count looks at: two weeks, because a longer look reads the whole book on every screen open. */
        const val UNSENT_LOOKBACK = 14
        private val CODE = Regex("^[2-9A-HJ-NP-Z]{$CODE_LENGTH}$")
    }

    fun isInABox(): Boolean = id.boxId != null

    fun newCode(): String = (1..CODE_LENGTH).map { ALPHABET[random.nextInt(ALPHABET.length)] }.joinToString("")

    /** Creates the box on this phone and returns its code, which the merchant sends to the others. */
    fun createBox(name: String): String {
        val code = newCode()
        val clean = name.trim()
        // Made here: the box starts empty and this book knows what it handed it, so the screen has nothing to warn about.
        store.ensureBox(code, clean, createdHere = true)
        id.boxId = code
        id.boxName = clean
        return code
    }

    /** Joins an existing box by its code. False means the code is not a box code, and nothing changed. */
    fun joinBox(code: String, name: String = ""): Boolean {
        val clean = code.trim().uppercase().replace(" ", "").replace("-", "")
        if (!CODE.matches(clean)) return false
        val cleanName = name.trim()
        store.ensureBox(clean, cleanName)
        id.boxId = clean
        id.boxName = cleanName
        return true
    }

    /** Leaves the box. The book stays exactly as it is on this phone; only the sharing stops. */
    fun leaveBox() {
        id.boxId?.let { store.deleteBox(it) }
        id.boxId = null
        id.boxName = ""
    }

    /** The first and last instant of [day] on this phone, which is the window the export covers. */
    fun dayWindow(day: LocalDate): Pair<Long, Long> {
        val start = day.atStartOfDay(zone).toInstant().toEpochMilli()
        val end = day.plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli() - 1
        return start to end
    }

    /**
     * The file for [day], or null when this phone is not in a box or the day has nothing new. The merchant sends the
     * text; nothing leaves the phone until they pick a conversation in the share sheet.
     */
    fun exportDay(day: LocalDate): String? = buildDay(day)?.text

    /**
     * The file for [day] and the stamps it earns, built without writing anything: counting the days that were never sent must
     * not stamp them, or the count would consume what it counts and those days could never be produced again.
     */
    private fun buildDay(day: LocalDate): app.qayyid.database.LedgerRepository.BuiltFile? {
        val box = id.boxId ?: return null
        val (from, to) = dayWindow(day)
        val built = store.buildBoxFile(box, id.deviceId, id.deviceName, System.currentTimeMillis(),
            day.toString(), day.toString(), from, to)
        // A day with only a rename or an archive has no operations but still has something to send.
        return if (changesIn(built.text) == 0) null else built
    }

    /**
     * Stamps the rows of [day]'s file, and only after that file has actually left the phone. Rebuilding is a read: the same day
     * yields the same rows and the same stamps.
     */
    fun stampDay(day: LocalDate) {
        buildDay(day)?.let { store.applyStamps(it.stamps) }
    }

    /** What a file holds that is worth sending: its operations, or, when it has none, the customers it carries. */
    fun changesIn(text: String): Int {
        val f = SharedBox.decode(text, id.boxId ?: "").file ?: return 0
        return if (f.ops.isEmpty()) f.parties.size else f.ops.size
    }

    /**
     * How many of the [lookback] days before [today] hold something to send that this phone never handed off. The export is one day
     * at a time, so a day nobody sent is otherwise invisible: the other phone simply never gets it. A day is counted once it has
     * changes ([exportDay] non-null) and is not in [sent].
     */
    /** The days this book already handed off for the box it is in. Empty when the book is in no box. */
    fun sentDays(): Set<String> = id.boxId?.let { store.boxSentDays(it) } ?: emptySet()

    /** Records a day as handed off, in the book. Called only after WhatsApp actually opened. */
    fun markDaySent(day: LocalDate) { id.boxId?.let { store.markBoxDaySent(it, day.toString()) } }

    fun unsentDays(today: LocalDate, sent: Set<String>, lookback: Int = UNSENT_LOOKBACK): Int =
        (1..lookback).count { back -> val d = today.minusDays(back.toLong()); d.toString() !in sent && exportDay(d) != null }

    /** What exporting a day came to. A failure is its own answer: it must never read as an empty day. */
    sealed class DayFile {
        data object Nothing : DayFile()
        class Ready(val text: String) : DayFile()
        class Failed(val cause: Exception) : DayFile()
    }

    fun exportDayChecked(day: LocalDate): DayFile = try {
        exportDay(day)?.let { DayFile.Ready(it) } ?: DayFile.Nothing
    } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (e: Exception) { DayFile.Failed(e) }

    /** Create, join and leave touch storage. A failure comes back as a result instead of escaping a click; the box state is unchanged then. */
    fun tryCreateBox(name: String): kotlin.Result<String> = runCatching { createBox(name) }
    fun tryJoinBox(code: String, name: String = ""): kotlin.Result<Boolean> = runCatching { joinBox(code, name) }
    fun tryLeaveBox(): kotlin.Result<Unit> = runCatching { leaveBox() }

    /**
     * Sends [text] into WhatsApp, or WhatsApp Business, and nowhere else. The merchant is told the file goes to a WhatsApp
     * group, so the app does not open a chooser where he could pick something else. Throws ActivityNotFoundException when
     * neither is installed: the caller says so and nothing else opens.
     */
    fun shareWhatsapp(text: String, day: LocalDate) =
        SharedBoxFiles.startWhatsapp(ctx, text, SharedBoxFiles.fileName(day.toString(), id.boxName))

    /** The file written and the send intent built, so the caller can do the disk work off the main thread. */
    fun whatsappSend(text: String, day: LocalDate): android.content.Intent =
        SharedBoxFiles.sendIntent(ctx, text, SharedBoxFiles.fileName(day.toString(), id.boxName))

    /** Starts an intent from [whatsappSend]: the only part of the share that touches the screen. */
    fun startSend(send: android.content.Intent) = SharedBoxFiles.startSend(ctx, send)

    /**
     * A file the merchant picked or opened. Null means this phone is in no box: a book that shares with nobody must never
     * take another shop's file, and the box id being absent is not the same as a file from the wrong box.
     */
    fun importFile(uri: Uri, now: Long = System.currentTimeMillis()): LedgerRepository.ImportOutcome? {
        if (id.boxId == null) return null
        val text = SharedBoxFiles.read(ctx, uri) ?: return unreadable
        return importText(text, now)
    }

    fun importText(text: String, now: Long = System.currentTimeMillis()): LedgerRepository.ImportOutcome? {
        if (id.boxId == null) return null
        val outcome = store.importBox(text, id.boxId, id.deviceId, id.deviceName, now)
        // Remember only what arrived here. The members list says exactly this and nothing more.
        if (outcome.ok) {
            val from = SharedBox.decode(text, id.boxId).file?.header
            if (from != null && from.deviceId.isNotEmpty() && from.deviceId != id.deviceId) {
                id.memberSeen(from.deviceId, from.deviceName, LocalDate.now(zone).toString())
            }
        }
        return outcome
    }

    private val unreadable: LedgerRepository.ImportOutcome
        get() = LedgerRepository.ImportOutcome(readError = SharedBox.ReadError.CORRUPT)
}
