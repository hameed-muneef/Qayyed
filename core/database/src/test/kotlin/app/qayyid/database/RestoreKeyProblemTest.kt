package app.qayyid.database

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

/**
 * The kept state, seen from the key path: an ordinary restore has no key to use, and it has to come back as a key problem that NAMES the mode,
 * with nothing created, deleted or rewritten on the way.
 */
class RestoreKeyProblemTest {
    @get:Rule val tmp = TemporaryFolder()

    private class Fake : KeyWrapper {
        override fun wrap(plain: ByteArray) = byteArrayOf(7) + plain.reversedArray()
        override fun unwrap(blob: ByteArray): ByteArray = blob.copyOfRange(1, blob.size).reversedArray()
    }

    private fun snapshot(dir: File) = dir.listFiles()!!.sortedBy { it.name }.map { it.name to it.readText() }.toSet()

    @Test fun anOrdinaryRestoreWhileTheKeyIsKeptReportsAKeyProblemAndChangesNothing() {
        val dbDir = tmp.newFolder("databases"); val keyDir = tmp.newFolder("nobackup")
        File(dbDir, "qayyid-personal.db").writeText("book")            // the database is there
        File(keyDir, "db_key.personal.new").writeText("kept")          // the only key, still under the staged name
        val keys = DatabaseKeyFile(File(keyDir, "db_key.personal.bin"), Fake()) { File(dbDir, "qayyid-personal.db").exists() }
        val before = snapshot(keyDir)
        val problem = try { ordinaryRestoreKey("personal", keys); null } catch (e: KeyProblem) { e }
        assertNotNull("an ordinary restore must not be handed a key it does not have", problem)
        assertEquals("the problem names the mode", "personal", problem!!.modeKey)
        assertEquals("and what kind of key trouble it is", DbKeyProblem.MISSING, problem.kind)
        assertEquals("nothing in the key directory was created, deleted or rewritten", before, snapshot(keyDir))
        assertFalse("in particular no active key was invented", File(keyDir, "db_key.personal.bin").exists())
        assertEquals("and the book is untouched", "book", File(dbDir, "qayyid-personal.db").readText())
    }

    @Test fun anOrdinaryRestoreWithItsKeyPresentGetsThatKey() {
        val dbDir = tmp.newFolder("databases"); val keyDir = tmp.newFolder("nobackup")
        File(dbDir, "qayyid-personal.db").writeText("book")
        val keys = DatabaseKeyFile(File(keyDir, "db_key.personal.bin"), Fake()) { File(dbDir, "qayyid-personal.db").exists() }
        File(keyDir, "db_key.personal.bin").writeText(String(Fake().wrap(ByteArray(32) { 3 })))
        assertEquals("the mode's own key comes back", 3, ordinaryRestoreKey("personal", keys).first().toInt())
    }
}
