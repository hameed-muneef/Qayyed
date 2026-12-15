package app.qayyid.database

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import app.qayyid.backup.BackupMode
import app.qayyid.backup.Secret
import java.io.ByteArrayOutputStream
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * The two currency-decimals branches in the reader, each driven to its own refusal.
 *
 * The reader refuses a currency row whose declared decimals disagree with the app (BackupService.kt:304), and a row in a container older than
 * 7 that declares anything but hundredths (:310). Both are CURRENCY_DECIMALS, and both are checked before the row is written, so nothing of the
 * merchant's is touched either way. They are different facts about a file - one contradicts this build, one cannot have been written by any
 * build that knew about scales - and this pins each to its own branch by the numbers in the reason.
 *
 * Reachability, said plainly because it decides how much these cases prove: the first branch is reachable through the writer (a book whose
 * currency row carries a foreign exponent, which is what a hand-edited file or a file from a build with a different currency table looks like).
 * The second is NOT reachable through any real build: export derives the container from the rows, so a row carrying three decimals raises the
 * file to 7 by itself. It is built here with the writer's test-only container override, which is the hook that exists to write the file an
 * older build would have written.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class RestoreCurrencyDecimalsTest {
    private val ctx: Context = ApplicationProvider.getApplicationContext()
    private val dbs = mutableListOf<QayyidDatabase>()
    private val pw = "pw-123".toCharArray()
    private val rk = ByteArray(32) { (it * 5).toByte() }
    private var tick = 0L

    @After fun tearDown() = dbs.forEach { it.close() }

    /** A book that holds KWD beside YER: KWD is the app's own three-decimal currency, so its row is the one a scale disagreement rides on. */
    private fun book(): QayyidDatabase {
        val db = QayyidDatabaseFactory.inMemoryForTests(ctx); dbs += db
        val repo = LedgerRepository(db, clock = { TestClock.at(tick++) })
        repo.setupBusiness("Shop", "YE", listOf("YER", "KWD"))
        return db
    }

    private fun exported(db: QayyidDatabase, containerVersion: Int? = null): ByteArray {
        val out = ByteArrayOutputStream()
        BackupService(db).export(out, pw, rk, "test", iterations = 1000, mode = BackupMode.BUSINESS,
            testOnlyContainerVersion = containerVersion)
        return out.toByteArray()
    }

    private fun refusalOf(bytes: ByteArray): RestoreFailedException {
        val dst = QayyidDatabaseFactory.inMemoryStagingForTests(ctx).also { dbs += it }
        return try {
            BackupService.restoreInto(dst, bytes, Secret.Password(pw), expectMode = BackupMode.BUSINESS)
            throw AssertionError("the reader accepted a file it must refuse")
        } catch (e: RestoreFailedException) { e }
    }

    @Test fun aFileThatDeclaresTheWrongDecimalsIsRefusedByTheFirstBranch() {
        val db = book()
        // The row the file carries says two decimals for a currency this app reads at three: a tenfold error if it were accepted.
        db.openHelper.writableDatabase.execSQL("UPDATE currency SET minor_exponent = 2 WHERE code = 'KWD'")
        val e = refusalOf(exported(db))
        assertEquals(RestoreRefusal.CURRENCY_DECIMALS.code, e.code)
        assertTrue("the reason names the disagreement: " + e.reason, e.reason.contains("declares 2 decimals; this app reads it at 3"))
        assertEquals("and it is not the pre-7 branch", -1, e.reason.indexOf("file version 6"))
    }

    @Test fun aPreSevenFileThatDeclaresThreeDecimalsIsRefusedByTheSecondBranch() {
        val db = book()
        // KWD as this app writes it (three decimals) inside a container older than 7: no build that knew about scales wrote that file, and an
        // older phone would read every KWD amount in it at the wrong scale.
        val e = refusalOf(exported(db, containerVersion = 6))
        assertEquals(RestoreRefusal.CURRENCY_DECIMALS.code, e.code)
        assertTrue("the reason names the container: " + e.reason, e.reason.contains("declares 3 decimals; this app reads it at 3"))
        assertTrue("and the version it came in: " + e.reason, e.reason.contains("file version 6"))
    }

    @Test fun theTwoBranchesAreNotTheSameFact() {
        val first = run {
            val db = book(); db.openHelper.writableDatabase.execSQL("UPDATE currency SET minor_exponent = 2 WHERE code = 'KWD'")
            refusalOf(exported(db))
        }
        val second = refusalOf(exported(book(), containerVersion = 6))
        assertEquals("one code, because the merchant's next step is the same for both", first.code, second.code)
        assertNotEquals("but two reasons, because they are two different facts about the file", first.reason, second.reason)
    }
}
