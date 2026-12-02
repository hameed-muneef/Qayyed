# Harness notes

Rules that cost a run each to learn. They are general: each one applies to any Compose case in this repo, not only the case
that found it.

## Device state

- **A case that changes device state must put it back in `@After`, not on the line after the assertion.** `mainFlows` set
  `font_scale 2.0` and reset it one line after two assertions on the large-text customer list. The first of those failed, the
  reset never ran, and every case behind it in the same process ran at 2.0 without asking: the customer list waited for a
  button that at 2.0 is the last item of a 24-row list, and the cashbook case looked for a tile that at 2.0 is one grid cell
  per row below the fold. Both read as app defects and were not. One failed assertion was enough to corrupt the run.
- **A theme change can bring the app back through its lock screen.** On API 36 the dark-theme step left the PIN screen up and
  the wait for Home timed out. A step that changes theme relaunches and enters the PIN like every other launch here.

## Reading the semantics tree

- **Existence is not display, and bounds are not placement.** A Lazy list pre-composes the item just past the fold and does
  not place it. It is in the tree, and its last bounds can look like they sit inside the viewport, so a check of existence
  plus geometry says "on screen" while `assertIsDisplayed` correctly says "not displayed". `placed()` requires
  `layoutInfo.isPlaced` and a non-empty size. The evidence that settled it: a node at `Rect(0,300,280,508)` inside a
  `(0,300,320,572)` viewport, on a screen whose pixels showed two other rows.
- **A merged node's semantics children are legitimately empty.** Any "this card has content" check must read the merged text
  (`SemanticsProperties.Text` on the node's own configuration, plus its descendants), never `children.isNotEmpty()`.
- **A test tag is not a unique key.** `backToHome` must require `tab_0` to be *selected*, not present: the bottom bar is on
  every main tab, so a present check returns on the first look and leaves the case on the wrong screen.
- **`ScrollAxisRange.value` and `.maxValue` are functions.** Logging them without calling them prints `Function0<Float>` four
  times, which reads like a measurement and is not one.
- **A focused text field's blinking cursor is an infinite animation.** Compose never reports idle while it runs: on API 36 a
  search screen sat for 120s after the digits were typed and the watchdog called it a hang. Send TAB (`input keyevent 61`)
  before waiting.

## Gestures

- **A fixed dp margin from the edges of a scrollable collapses on a short one.** The reveal used `bottom - 120f` to
  `top + 120f`; on a 272dp-tall list that is 32dp of travel, and twenty of those cannot cross a 24-row list. Use a fraction
  of the scrollable's own height: the same gesture on a tall list, an actually-moving one on a short list.
- **A swipe that changes nothing and a list that cannot scroll look identical afterwards.** Record the container's scroll
  range before and after, and run the container's own `ScrollBy` action when the swipe did nothing, before concluding
  anything about the app.

## Evidence

- **File names must be slugged.** Evidence files for tags with Arabic and spaces in them silently produced no file at all, so
  the dump of the exact step that failed was lost twice and two failures arrived with no evidence. Tags go through `slug()`;
  the tag itself is still written inside the file.
- **One long case is a blind spot.** `mainFlows` is one case covering the theme, the large-text pass, the cashbook look pass,
  the reminders, the base-currency prefs, the statements and the launcher icon. A failure at the cashbook stops four checks
  from being reached at all, and they report as nothing rather than as passing.
