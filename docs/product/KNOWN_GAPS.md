# Known gaps and risks (not fixed on purpose or not yet fixed)

Honest list. Each item says why it is open. Nothing here is hidden behind a green test.

## Licence design (not changed: the licence model is owner-decided)
- **M3, clock jump and high_water.** The licence check stores the highest time it has seen (`high_water`) to catch a phone clock set backwards. If the clock jumps far FORWARD once (wrong date, then corrected), the stored high-water stays ahead and a valid licence can look expired or "clock tampered" until real time catches up. Not changed. Decision for the owner: whether to allow a one-time reset by re-pasting the same licence.
- **L10, licence design point from the review.** Recorded as a known risk only. No change to the model or the verifier.

## Backup and restore
- **L1, second restore removes the first undo copy early.** `DatabaseSwap.swap` deletes the old `previous-*` before the new swap is verified. If the second restore then fails and rolls back, the first undo copy is already gone. Not fixed (needs a two-step rename in the swap).
- "Until the next successful backup" and secure deletion of `previous-*` (design section 6) are not implemented; it is a plain delete after 7 days.
- **M4, export to a chosen file.** The backup is now built and fully checked in memory before the destination is opened, and the destination is read back and compared byte by byte. A provider that truncates an existing file on open can still lose an older backup if the copy itself fails midway. No warning text was added (no new Arabic text without approval).

## Reminders
- Reminder state is cleared after a restore (the keys belong to the old data). Snooze and interval have no screen yet (needs approved Arabic labels).

## Statements
- An invalid date only turns the field red. No message text (L13: awaiting a decision on whether a message is needed).
