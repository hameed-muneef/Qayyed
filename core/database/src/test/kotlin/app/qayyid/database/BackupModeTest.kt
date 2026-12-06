package app.qayyid.database

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import app.qayyid.backup.BackupMode
import app.qayyid.backup.CorruptBackupException
import app.qayyid.backup.NewerFormatException
import app.qayyid.backup.Qyb
import app.qayyid.backup.Secret
import app.qayyid.domain.Minor
import app.qayyid.domain.Result
import app.qayyid.domain.Side
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream

/** The mode is in the clear header of the container, so it is bound by the AAD of every chunk. Business stays 5, personal is 6. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class BackupModeTest {
    private val ctx: Context = ApplicationProvider.getApplicationContext()
    private val dbs = mutableListOf<QayyidDatabase>()
    private val pw = "pw-123".toCharArray()
    private val rk = ByteArray(32) { (it * 5).toByte() }
    private lateinit var src: QayyidDatabase

    @Before fun setUp() {
        src = QayyidDatabaseFactory.inMemoryForTests(ctx); dbs += src
        val repo = LedgerRepository(src)
        repo.setupBusiness("Shop", "YE", listOf("YER"))
        val p = (repo.addParty("Ali", null, true, false) as Result.Ok).value
        repo.recordDebt(p, Side.RECEIVABLE, "YER", Minor(100), "2026-01-01")
    }

    @After fun tearDown() = dbs.forEach { it.close() }

    private fun export(mode: BackupMode? = null): ByteArray {
        val out = ByteArrayOutputStream()
        if (mode == null) BackupService(src).export(out, pw, rk, "t", now = 5L, iterations = 1000, mode = app.qayyid.backup.BackupMode.BUSINESS)
        else BackupService(src).export(out, pw, rk, "t", now = 5L, iterations = 1000, mode = mode)
        return out.toByteArray()
    }

    private fun staging() = QayyidDatabaseFactory.inMemoryStagingForTests(ctx).also { dbs += it }
    private fun header(b: ByteArray) = Qyb.readHeader(ByteArrayInputStream(b))

    @Test fun businessStaysContainer5WithNoModeKey() {
        val h = header(export())
        assertEquals(5L, h["format_version"]); assertTrue(!h.containsKey("mode"))
        assertEquals(BackupFileInfo(BackupMode.BUSINESS, 5), BackupService.peek(export()))
        assertEquals(BackupMode.BUSINESS, BackupService.restoreInto(staging(), export(), Secret.Password(pw), expectMode = app.qayyid.backup.BackupMode.BUSINESS).mode)
    }

    @Test fun personalIsContainer6AndNamesItsMode() {
        val f = export(BackupMode.PERSONAL)
        val h = header(f)
        assertEquals(6L, h["format_version"]); assertEquals("personal", h["mode"])
        assertEquals(BackupFileInfo(BackupMode.PERSONAL, 6), BackupService.peek(f))
        assertEquals(BackupMode.PERSONAL, BackupService.restoreInto(staging(), f, Secret.Password(pw), expectMode = app.qayyid.backup.BackupMode.PERSONAL).mode)
    }

    @Test fun aFileForTheOtherModeIsRefusedBeforeAnythingIsOpened() {
        val dst = staging()
        val e = assertFailsWith<WrongModeException> {
            // A wrong password too: the mode check comes first, so it is not reported as a wrong secret.
            BackupService.restoreInto(dst, export(BackupMode.PERSONAL), Secret.Password("x".toCharArray()), expectMode = app.qayyid.backup.BackupMode.BUSINESS)
        }
        assertEquals(BackupMode.PERSONAL, e.found); assertEquals(BackupMode.BUSINESS, e.expected)
        assertEquals(0, dst.ledgerDao().entryCount())
        assertFailsWith<WrongModeException> { BackupService.restoreInto(staging(), export(), Secret.Password(pw), expectMode = app.qayyid.backup.BackupMode.PERSONAL) }
        BackupService.restoreInto(staging(), export(BackupMode.PERSONAL), Secret.Password(pw), expectMode = app.qayyid.backup.BackupMode.PERSONAL)
    }

    @Test fun editingTheModeInTheHeaderBreaksDecryption() {
        val f = export(BackupMode.PERSONAL)
        val edited = String(f, Charsets.ISO_8859_1).replaceFirst("\"mode\":\"personal\"", "\"mode\":\"business\"").toByteArray(Charsets.ISO_8859_1)
        assertEquals(BackupMode.BUSINESS, BackupService.peek(edited).mode) // the clear header reads as edited, which is why it is only trusted once it opens
        // The header hash is part of every chunk's AAD: the edited file fails authentication, restoring nothing.
        val dst = staging()
        assertFailsWith<CorruptBackupException> { BackupService.restoreInto(dst, edited, Secret.Password(pw), expectMode = app.qayyid.backup.BackupMode.BUSINESS) }
        assertEquals(0, dst.ledgerDao().entryCount())
    }

    @Test fun aModelessFileNeverRestoresAsPersonal() {
        assertFailsWith<WrongModeException> { BackupService.restoreInto(staging(), export(), Secret.Password(pw), expectMode = app.qayyid.backup.BackupMode.PERSONAL) }
    }

    /** Replaces text in the clear header AND rewrites its 4-byte length prefix (magic, then length, then header), so the edit is read as a header. */
    private fun editHeader(f: ByteArray, from: String, to: String): ByteArray {
        val magic = 8 // QYDBKUP + version byte
        val len = java.nio.ByteBuffer.wrap(f, magic, 4).int
        val header = String(f, magic + 4, len, Charsets.UTF_8)
        check(header.contains(from)) { "header has no $from" }
        val newHeader = header.replaceFirst(from, to).toByteArray(Charsets.UTF_8)
        return f.copyOfRange(0, magic) + java.nio.ByteBuffer.allocate(4).putInt(newHeader.size).array() + newHeader + f.copyOfRange(magic + 4 + len, f.size)
    }

    @Test fun aModeInAnOlderContainerIsNotOurFile() {
        val v5 = editHeader(export(), "\"app_version\"", "\"mode\":\"personal\",\"app_version\"")
        assertEquals(5L, header(v5)["format_version"]); assertEquals("personal", header(v5)["mode"]) // the edit really is read as a header
        val e = assertFailsWith<CorruptBackupException> { BackupService.peek(v5) }
        assertTrue(e.message!!.contains("older container"))
    }

    @Test fun anUnknownModeIsNotOurFile() {
        val odd = editHeader(export(BackupMode.PERSONAL), "\"mode\":\"personal\"", "\"mode\":\"company\"")
        assertEquals("company", header(odd)["mode"])
        val e = assertFailsWith<CorruptBackupException> { BackupService.peek(odd) }
        assertTrue(e.message!!.contains("unknown mode"))
    }

    @Test fun aV6FileWithNoModeIsNotOurFile() {
        val none = editHeader(export(BackupMode.PERSONAL), "\"mode\":\"personal\",", "")
        assertEquals(null, header(none)["mode"])
        assertTrue(assertFailsWith<CorruptBackupException> { BackupService.peek(none) }.message!!.contains("unknown mode"))
    }

    @Test fun aNewerContainerIsRefusedAsNewer() {
        val newer = Qyb.FORMAT_VERSION + 1
        val f = editHeader(export(BackupMode.PERSONAL), "\"format_version\":6", "\"format_version\":$newer")
        assertEquals(newer.toLong(), header(f)["format_version"])
        assertEquals(newer, assertFailsWith<NewerFormatException> { BackupService.peek(f) }.found)
    }

    @Test fun decryptKeepsItsOwnVersionGuard() {
        // peek refuses first in the restore path, so the guard inside Qyb.decrypt is exercised directly.
        val newer = Qyb.FORMAT_VERSION + 1
        val f = editHeader(export(BackupMode.PERSONAL), "\"format_version\":6", "\"format_version\":$newer")
        assertEquals(newer, assertFailsWith<NewerFormatException> { Qyb.decrypt(ByteArrayInputStream(f), Secret.Password(pw)) }.found)
    }

    @Test fun exportRefusesPersonalBelowContainer6() {
        val out = ByteArrayOutputStream()
        assertFailsWith<IllegalArgumentException> { BackupService(src).export(out, pw, rk, "t", now = 5L, iterations = 1000, mode = app.qayyid.backup.BackupMode.PERSONAL, formatVersion = 5) }
        assertEquals(0, out.size())
    }
}

private inline fun <reified T : Throwable> assertFailsWith(block: () -> Unit): T {
    try { block() } catch (e: Throwable) { if (e is T) return e; throw AssertionError("expected " + T::class.java.simpleName + " but got " + e, e) }
    throw AssertionError("expected " + T::class.java.simpleName + ", nothing was thrown")
}
