package app.qayyid.data

/**
 * Whether this book can say what it already handed to the box it is in.
 *
 * A box this book CREATED starts empty, so its history is known and the screen says nothing. A box joined by code is the one whose
 * prior days this phone cannot know - unless the book arrived with a restore behind it, which carries the days and therefore the
 * answer. The line «السجل السابق غير معروف هنا.» is only true in the last case, and it was showing on boxes made here as well
 * (Fateh, 14 Dec 2026).
 *
 * One function so the rule is a line a case can read, and so the screen cannot grow a second version of it.
 */
object BoxHistory {
    fun isKnown(inBox: Boolean, sentDays: Set<String>, createdHere: Boolean): Boolean =
        !inBox || createdHere || sentDays.isNotEmpty()
}
