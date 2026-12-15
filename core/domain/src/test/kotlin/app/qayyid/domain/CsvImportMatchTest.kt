package app.qayyid.domain

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * Which party an imported row belongs to. The rule the merchant's money depends on: a row joins a customer only when the name and
 * the phone both agree, and a row with no phone never joins one by itself - the worst outcome here is a second «أحمد» quietly
 * collecting half of one man's debts.
 */
class CsvImportMatchTest {
    private fun row(name: String, phone: String?) = CsvImport.Row(
        line = 2, name = name, phone = phone, side = Side.RECEIVABLE, isDebt = true,
        currency = "YER", amountMinor = 50_000L, date = "2026-12-01", note = null, problem = null,
    )

    private fun party(id: String, name: String, phone: String?) = CsvImportMatch.Party(id, name, phone)

    @Test fun theSameNameAndTheSamePhoneJoin() {
        val m = CsvImportMatch.match(listOf(row("علي", "777123456")), listOf(party("p1", "علي", "777123456"))).single()
        assertEquals(CsvImportMatch.Kind.EXISTING, m.kind)
        assertEquals("p1", m.partyId)
    }

    @Test fun phonesAreComparedOnTheirDigits() {
        val m = CsvImportMatch.match(listOf(row("علي", "777 123 456")), listOf(party("p1", "علي", "777123456"))).single()
        assertEquals(CsvImportMatch.Kind.EXISTING, m.kind)
    }

    @Test fun theSameNameWithADifferentPhoneIsNeverMerged() {
        val m = CsvImportMatch.match(listOf(row("علي", "777000000")), listOf(party("p1", "علي", "777123456"))).single()
        assertEquals(CsvImportMatch.Kind.AMBIGUOUS, m.kind)
        assertNull(m.partyId)
        assertEquals(listOf("p1"), m.candidates.map { it.id })
    }

    @Test fun aRowWithNoPhoneNeverJoinsAnExistingPartyEvenWhenTheNameIsUnique() {
        val m = CsvImportMatch.match(listOf(row("أحمد", null)), listOf(party("p1", "أحمد", "777123456"))).single()
        assertEquals(CsvImportMatch.Kind.AMBIGUOUS, m.kind)
        assertNull(m.partyId)
        assertEquals(listOf("p1"), m.candidates.map { it.id })
    }

    @Test fun anUnknownNameIsNew() {
        val m = CsvImportMatch.match(listOf(row("سالم", "777999999")), listOf(party("p1", "علي", "777123456"))).single()
        assertEquals(CsvImportMatch.Kind.NEW, m.kind)
        assertTrue(m.candidates.isEmpty())
    }

    @Test fun twoPartiesOfOneNameAreToldApartByThePhone() {
        val book = listOf(party("p1", "علي", "777111111"), party("p2", "علي", "777222222"))
        val m = CsvImportMatch.match(listOf(row("علي", "777222222")), book).single()
        assertEquals(CsvImportMatch.Kind.EXISTING, m.kind)
        assertEquals("p2", m.partyId)
    }

    @Test fun twoPartiesOfOneNameWithNoPhoneInTheRowAreBothOffered() {
        val book = listOf(party("p1", "علي", "777111111"), party("p2", "علي", "777222222"))
        val m = CsvImportMatch.match(listOf(row("علي", null)), book).single()
        assertEquals(CsvImportMatch.Kind.AMBIGUOUS, m.kind)
        assertEquals(listOf("p1", "p2"), m.candidates.map { it.id })
    }

    @Test fun namesAreComparedThroughTheAppsOwnNormalisation() {
        // The alef forms and a trailing space are the same name to the people search, so they are the same name here.
        val book = listOf(party("p1", "علي ", "777123456"))
        val m = CsvImportMatch.match(listOf(row("على", "777123456")), book).single()
        assertEquals(CsvImportMatch.Kind.EXISTING, m.kind)
    }

    @Test fun everyRowGetsAnAnswerInFileOrder() {
        val rows = listOf(row("علي", "777123456"), row("سالم", null), row("علي", "777000000"))
        val answers = CsvImportMatch.match(rows, listOf(party("p1", "علي", "777123456")))
        assertEquals(3, answers.size)
        assertEquals(listOf(CsvImportMatch.Kind.EXISTING, CsvImportMatch.Kind.NEW, CsvImportMatch.Kind.AMBIGUOUS), answers.map { it.kind })
    }

    @Test fun anArchivedPartyIsNeverJoinedByItselfEvenOnAnExactMatch() {
        // He was deleted from the lists; an import must not quietly put money back on an account the merchant cannot see.
        val book = listOf(CsvImportMatch.Party("p1", "علي", "777123456", archived = true))
        val m = CsvImportMatch.match(listOf(row("علي", "777123456")), book).single()
        assertEquals(CsvImportMatch.Kind.AMBIGUOUS, m.kind)
        assertNull(m.partyId)
        assertTrue(m.candidates.single().archived, "the candidate says it is archived")
    }

    @Test fun aLiveAndAnArchivedPartyOnTheSamePhoneAreBothOfferedRatherThanOnePicked() {
        // Two accounts, one hidden: the row could be either, and the app must not choose the one the merchant cannot see - nor
        // choose for him at all.
        val book = listOf(
            CsvImportMatch.Party("p1", "علي", "777123456", archived = true),
            CsvImportMatch.Party("p2", "علي", "777123456", archived = false),
        )
        val m = CsvImportMatch.match(listOf(row("علي", "777123456")), book).single()
        assertEquals(CsvImportMatch.Kind.AMBIGUOUS, m.kind)
        assertEquals(listOf("p1", "p2"), m.candidates.map { it.id })
        assertTrue(m.candidates.first { it.id == "p1" }.archived)
    }
}
