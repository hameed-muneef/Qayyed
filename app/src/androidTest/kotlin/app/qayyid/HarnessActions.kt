package app.qayyid

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.layout.boundsInParent
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.SemanticsProperties.Disabled
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.junit4.ComposeTestRule
import androidx.compose.ui.test.TouchInjectionScope
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.hasScrollToIndexAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performScrollToIndex
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.click
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeDown
import androidx.compose.ui.test.swipeUp
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection

/**
 * The harness's own clicks, text input and scrolls: every one of them decides from enumerated nodes and fails with our own line.
 *
 * Why this file exists. Compose's test actions build their failure message with fetchSemanticsNode -> printToString, which walks
 * every SemanticsNode, and that walk rebuilds LayoutNode.collapsedSemantics on the calling thread (LayoutNode.kt:433 ->
 * observeSemanticsReads -> SnapshotStateObserver.observeReads). With main inside a measure at that instant the guard throws and
 * takes the app process with it: run 48495191917 (customerListReachesTheLastParty, performScrollToNode) and run 48491164361
 * (previousThreadId=1299, current=main). A harness that fails should cost one case, not the leg.
 *
 * So each action here is two parts: a read by enumeration, which builds nothing and whose count is decided here with the tag, the
 * count and the step in the message, and then the action itself, invoked deliberately on main, which is the thread Compose
 * invokes it on (Actions.kt:626 -> testOwner.runOnUiThread). Typing, a clearance and a scroll are semantics actions and are
 * invoked as such. A tap and a gesture are touches: those go through Compose's injector, because a touch is the only thing that
 * hit-tests, so an overlay, a scrim or a disabled node behaves as it would under a finger. The injector's own fetch is left with
 * a count we have already read, which is a race rather than a state we never checked: that is the trade, made on purpose, over
 * taps that could not miss.
 */

/** The one node carrying [tag], or our own line saying how many there were. */
internal fun ComposeTestRule.oneNodeWithTag(tag: String, step: String, unmerged: Boolean = false): SemanticsNode {
    val nodes = onAllNodesWithTag(tag, unmerged).fetchSemanticsNodes()
    if (nodes.size != 1) {
        throw AssertionError("tag " + tag + " is " + nodes.size + " node(s), not one, so it was not acted on; step: " + step)
    }
    return nodes[0]
}

/** The first node carrying [tag], or our own line when there is none. For the places that act on "whichever one is there". */
internal fun ComposeTestRule.firstNodeWithTag(tag: String, step: String, unmerged: Boolean = false): SemanticsNode {
    val nodes = onAllNodesWithTag(tag, unmerged).fetchSemanticsNodes()
    if (nodes.isEmpty()) throw AssertionError("no node with tag " + tag + ", so nothing was acted on; step: " + step)
    return nodes[0]
}

/** How long the node has to stay put before the touch is injected, and how long we are willing to wait for that. */
private const val STILL_GAP_MS = 60L
private const val STILL_LIMIT_MS = 3_000L

/**
 * The node, once its place on screen has stopped moving.
 *
 * A tap here is a real touch, and Compose's click() is a down and an up about 60 ms apart. If the layout moves under it in that
 * window - the soft keyboard opening or closing over a screen that pads for it is the one that happens - the down and the up can
 * land on different things and the app never receives a click. From the outside that is indistinguishable from a navigation that
 * was swallowed: nothing in the trace at all, no recomposition, no route. Run 48863066962's RecreateDuringWriteTest failure is
 * exactly that: the tap on add_first was injected at 20:09:19.775 with the keyboard mid-transition over the app window (the IME
 * was deactivating at .645, bound again at .646 and .764, and gone at .891), and MainActivity logged no lock-decision line after
 * .557, which is its own marker that the composition never ran again.
 *
 * So the touch waits for two identical samples of the node's position and size, [STILL_GAP_MS] apart, and the wait is bounded:
 * a node that never settles is logged and tapped anyway, so this can turn a silent miss into a loud one but can never hang a case.
 */
internal fun ComposeTestRule.waitUntilStill(what: String, step: String, read: () -> SemanticsNode): SemanticsNode {
    val deadline = System.currentTimeMillis() + STILL_LIMIT_MS
    var previous: Pair<Offset, IntSize>? = null
    while (System.currentTimeMillis() < deadline) {
        val node = read()
        val at = node.positionInRoot to node.size
        if (at == previous) return node
        previous = at
        Thread.sleep(STILL_GAP_MS)
    }
    android.util.Log.w("QAYYID_CLICK", what + ": still moving after " + STILL_LIMIT_MS + " ms, so it was tapped anyway; step: " + step)
    return read()
}

/**
 * Taps the one node carrying [tag], through the real injector, at the node's own centre.
 *
 * The count is decided first, by enumeration, in our own line: that is the read that used to build the tree-walking message.
 * The tap itself is then a touch, not an OnClick action, so hit-testing, an overlay or a scrim over the node, and a disabled
 * node's swallow all behave exactly as they do under a finger. A disabled node is logged and still tapped: the app is what
 * swallows it, which is the behaviour two cases rely on (SharedBoxScreenTest taps a disabled send button and checks nothing
 * opened). What is left is a race on a count we have already read, which is the one risk we chose over taps that cannot miss.
 * The touch waits for the node to stop moving first (waitUntilStill): a tap that lands while the keyboard is resizing the screen
 * is not a swallow by the app, it is a touch that never arrived.
 */
internal fun ComposeTestRule.tapTag(tag: String, step: String) {
    val node = waitUntilStill(tag, step) { oneNodeWithTag(tag, step) }
    if (node.config.contains(SemanticsProperties.Disabled)) {
        android.util.Log.w("QAYYID_CLICK", "tag " + tag + ": the node is disabled, so the tap will be swallowed as a real one would be; step: " + step)
    }
    onAllNodesWithTag(tag).onFirst().performTouchInput { click() }
}

/**
 * Runs a node's own click action instead of tapping at its coordinates.
 *
 * For a card that sits in a scrolling list under another card with a text field in it: a coordinate tap on a stale or clipped rect lands
 * on whatever is in front, which twice put the caret in the closing card's counted-cash field and opened the keyboard (runs 49002268651
 * and 49028657324). A semantics action depends on nothing outside the app: if the node is there, its click runs.
 */
internal fun ComposeTestRule.clickActionTag(tag: String, step: String) {
    waitUntilStill(tag, step) { oneNodeWithTag(tag, step) }
    onNodeWithTag(tag).performSemanticsAction(androidx.compose.ui.semantics.SemanticsActions.OnClick)
}

/** Taps the first of the nodes carrying [tag], after the same count. For the places that act on "whichever one is there". */
internal fun ComposeTestRule.tapFirstTag(tag: String, step: String) {
    waitUntilStill(tag, step) { firstNodeWithTag(tag, step) }
    onAllNodesWithTag(tag).onFirst().performTouchInput { click() }
}

/** Taps the one node whose text is [text], after the same count. */
internal fun ComposeTestRule.tapText(text: String, step: String) {
    waitUntilStill(text, step) {
        val nodes = onAllNodesWithText(text).fetchSemanticsNodes()
        if (nodes.size != 1) {
            throw AssertionError("text '" + text + "' is " + nodes.size + " node(s), not one, so nothing was tapped; step: " + step)
        }
        nodes[0]
    }
    onAllNodesWithText(text).onFirst().performTouchInput { click() }
}

/** Taps the first of the nodes whose text is [text], after the same count. */
internal fun ComposeTestRule.tapFirstText(text: String, step: String) {
    val nodes = onAllNodesWithText(text).fetchSemanticsNodes()
    if (nodes.isEmpty()) throw AssertionError("no node with text '" + text + "', so nothing was tapped; step: " + step)
    onAllNodesWithText(text).onFirst().performTouchInput { click() }
}

/**
 * Types [text] into [tag]: focus, then the field's own InsertTextAtCursor action, both on main.
 *
 * performTextInput() does the same two steps (TextActions.kt:41-46: getNodeAndFocus, then performSemanticsAction), and every one
 * of its checks builds the tree-walking message when it fails. The node is read again between the two, because requesting focus
 * recomposes the field and a node held across that recomposition can be detached.
 */
internal fun ComposeTestRule.typeTag(tag: String, text: String, step: String) {
    val node = oneNodeWithTag(tag, step)
    if (node.config.contains(SemanticsProperties.Disabled)) {
        throw AssertionError("tag " + tag + " is disabled, so nothing was typed; step: " + step)
    }
    node.config.getOrNull(SemanticsActions.RequestFocus)?.let { focus -> runOnIdle { focus.action?.invoke() } }
    val insert = oneNodeWithTag(tag, step).config.getOrNull(SemanticsActions.InsertTextAtCursor)
        ?: throw AssertionError("tag " + tag + " publishes no InsertTextAtCursor action, so nothing was typed; step: " + step)
    runOnIdle { insert.action?.invoke(AnnotatedString(text)) }
}

/** Empties [tag] with its own SetText action on main, the step performTextClearance() takes (TextActions.kt:32-34). */
internal fun ComposeTestRule.clearTag(tag: String, step: String) {
    val set = oneNodeWithTag(tag, step).config.getOrNull(SemanticsActions.SetText)
        ?: throw AssertionError("tag " + tag + " publishes no SetText action, so nothing was cleared; step: " + step)
    runOnIdle { set.action?.invoke(AnnotatedString("")) }
}

/** The list's own ScrollToIndex action on main: performScrollToIndex without the fetch whose failure walks the tree (Actions.kt:153). */
internal fun ComposeTestRule.scrollListToIndex(listTag: String, index: Int, step: String) {
    val action = oneNodeWithTag(listTag, step).config.getOrNull(SemanticsActions.ScrollToIndex)
        ?: throw AssertionError("the list " + listTag + " publishes no ScrollToIndex, so it cannot be moved to " + index + "; step: " + step)
    runOnIdle { action.action?.invoke(index) }
}

/**
 * Brings [node] into its nearest scroll parent's viewport, the way performScrollTo() does, with no fetch that can build a message.
 *
 * Compose's version (Actions.kt:72-133) fetches the node by matcher first, and that fetch is the failure path that walks the tree;
 * the rest of it is arithmetic on nodes we already hold. The parent walk is the tree's own parent links, which builds nothing, and
 * the move is the parent's ScrollBy action on main, which is where Compose invokes it too (Actions.kt:128). The delta is Compose's
 * own rule: the smaller of the two sides' distances, and zero when the two sides disagree on direction.
 *
 * Returns true when a move was made, false when there is no scroll parent or nothing left to move, and says which in the log.
 */
internal fun ComposeTestRule.scrollIntoView(node: SemanticsNode, what: String): Boolean {
    var parent: SemanticsNode? = node.parent
    while (parent != null && !parent.config.contains(SemanticsActions.ScrollBy)) parent = parent.parent
    if (parent == null) {
        android.util.Log.w("QAYYID_CLICK", "scrollIntoView " + what + ": no scroll parent, so nothing was moved")
        return false
    }
    val coords = parent.layoutInfo.coordinates
    val viewport = coords.boundsInParent().translate(coords.parentLayoutCoordinates?.positionInRoot() ?: androidx.compose.ui.geometry.Offset.Zero)
    val at = node.positionInRoot
    val target = Rect(at.x, at.y, at.x + node.size.width, at.y + node.size.height)
    fun delta(a: Float, b: Float): Float = if (Math.signum(a) == Math.signum(b)) (if (kotlin.math.abs(a) < kotlin.math.abs(b)) a else b) else 0f
    var dx = delta(target.left - viewport.left, target.right - viewport.right)
    var dy = delta(target.top - viewport.top, target.bottom - viewport.bottom)
    val horizontal = parent.config.getOrNull(SemanticsProperties.HorizontalScrollAxisRange)
    val vertical = parent.config.getOrNull(SemanticsProperties.VerticalScrollAxisRange)
    if (horizontal?.reverseScrolling == true) dx = -dx
    if (parent.layoutInfo.layoutDirection == LayoutDirection.Rtl) dx = -dx
    if (vertical?.reverseScrolling == true) dy = -dy
    if ((dx != 0f && horizontal != null) || (dy != 0f && vertical != null)) {
        val by = parent.config[SemanticsActions.ScrollBy]
        runOnIdle { by.action?.invoke(dx, dy) }
        return true
    }
    return false
}

/**
 * Scrolls [tag] into its scroll parent's viewport, bounded, and settles after each move.
 *
 * performScrollTo() is a loop of the same shape (Actions.kt:74-79), and the cap here is the same kind of guard the list scroll
 * uses: a screen that keeps asking for another move fails at the cap with its own line instead of looping.
 */
internal fun ComposeTestRule.scrollToTag(tag: String, step: String, unmerged: Boolean = false) {
    var moves = 0
    while (moves < 8 && scrollIntoView(oneNodeWithTag(tag, step, unmerged), tag)) {
        moves++
        waitForIdle()
    }
    if (moves == 8) android.util.Log.w("QAYYID_CLICK", "scrollToTag " + tag + ": still moving after " + moves + " moves")
}

/**
 * Swipes the single root, after counting the roots ourselves.
 *
 * A swipe is raw input with no semantics action to invoke, so Compose's injector is the only way to make one, and its fetch is
 * what can build a tree-walking message. The count is therefore decided here first: zero roots, or several (an open bottom sheet
 * is its own window and makes two), fails with our own line and nothing is swiped.
 */
internal fun ComposeTestRule.swipeOnRoot(up: Boolean, step: String) {
    val roots = onAllNodes(isRoot()).fetchSemanticsNodes()
    if (roots.size != 1) throw AssertionError("swipe: " + roots.size + " roots on screen, not one, so nothing was swiped; step: " + step)
    onRoot().performTouchInput {
        if (up) swipeUp(startY = bottom - 150f, endY = top + 150f) else swipeDown(startY = top + 150f, endY = bottom - 150f)
    }
}

/**
 * Moves the one lazy list on screen to [tag] with a precise scroll, never a fling, and says whether the tag is now in the tree.
 *
 * Measured on the cashbook at f81135b (run 48962666013, PROBE_cashbook_scroll.txt): the add buttons sit at about 1000-1100 px of a
 * 1658 px list, and one full swipe travels about 1550. So a fling does not merely risk overshooting a control on this screen, it
 * reliably does, and a wait that sweeps by flinging walks straight past the button it is waiting for. performScrollToNode put the
 * same list at 1000 with both add buttons in the tree, so the precise call is what a case should use.
 *
 * Exactly one lazy list, or nothing: with two on screen, which one to move would be a guess, and that is reported rather than
 * guessed. A plain verticalScroll column has no ScrollToIndex, so the node itself is scrolled once it exists in the tree.
 */
internal fun ComposeTestRule.preciseScrollTo(tag: String, step: String): Boolean {
    // Nothing to do when the thing is already there, and moving anyway is not harmless: performScrollToNode scrolls the list to
    // the node, which moved a Home tile that was already on screen out of the tree and cost currenciesRatesAndDisplay its wait in
    // run 48967144558. So the precise call only runs when the tag is absent.
    if (runCatching { onAllNodesWithTag(tag).fetchSemanticsNodes().isNotEmpty() }.getOrDefault(false)) return true
    val lazyLists = runCatching { onAllNodes(hasScrollToIndexAction()).fetchSemanticsNodes() }.getOrDefault(emptyList())
    if (lazyLists.size == 1) {
        runCatching { onAllNodes(hasScrollToIndexAction())[0].performScrollToNode(hasTestTag(tag)) }
        return runCatching { onAllNodesWithTag(tag).fetchSemanticsNodes().isNotEmpty() }.getOrDefault(false)
    }
    if (onAllNodesWithTag(tag).fetchSemanticsNodes().isNotEmpty()) {
        runCatching { onNodeWithTag(tag).performScrollTo() }
    }
    val now = runCatching { onAllNodesWithTag(tag).fetchSemanticsNodes().isNotEmpty() }.getOrDefault(false)
    if (!now) {
        android.util.Log.w("QAYYID_CLICK", "preciseScrollTo " + tag + ": " + lazyLists.size + " lazy list(s) on screen, so nothing precise to move; step: " + step)
    }
    return now
}

/** The one lazy list back to its first item, precisely. False when there is no single lazy list to move. */
internal fun ComposeTestRule.preciseScrollToTop(step: String): Boolean {
    val lazyLists = runCatching { onAllNodes(hasScrollToIndexAction()).fetchSemanticsNodes() }.getOrDefault(emptyList())
    if (lazyLists.size != 1) return false
    return runCatching { onAllNodes(hasScrollToIndexAction())[0].performScrollToIndex(0) }.isSuccess
}

/** The first scrollable on screen, after counting: the injector's own fetch then has a node to find. */
internal fun ComposeTestRule.firstScrollable(step: String) = onAllNodes(hasScrollAction()).let { all ->
    if (all.fetchSemanticsNodes().isEmpty()) {
        throw AssertionError("no scrollable on screen, so nothing was swiped; step: " + step)
    }
    all.onFirst()
}

/** A gesture on the one node carrying [tag], after counting it ourselves: the gesture itself still goes through the injector. */
internal fun ComposeTestRule.touchOnTag(tag: String, step: String, block: TouchInjectionScope.() -> Unit) {
    oneNodeWithTag(tag, step)
    onNodeWithTag(tag).performTouchInput(block)
}

/**
 * The assertions, read the same way: enumerate, decide here, and fail with our own line.
 *
 * Every one of Compose's assert helpers fetches its node with fetchSemanticsNode and builds its failure message with
 * printToString, which is the tree walk this file exists to keep off the harness's failure paths. The decision itself is
 * small, so it is made here from the node we already hold.
 *
 * What each one checks, mirrored from Compose 1.7.5 rather than invented:
 *  - shown: exactly one node, placed, with clipped bounds in the window that overlap the root (AndroidAssertions.android.kt:26-60
 *    -> isInScreenBounds: the node's clipped window bounds must intersect the root view's visible rect). The harness has no
 *    handle on the view's global rect from here, so the overlap is taken against the root's own bounds, which is the same
 *    rectangle for a full-window compose root.
 *  - gone: no node at all.
 *  - exists: exactly one node.
 *  - text: the node's Text and EditableText items, the two lists Compose's text assertions read; contains is a substring of one
 *    item (or an exact item when substring is false), and is compares the item list, order-insensitive, as hasTextExactly does.
 *  - enabled: the Disabled property is absent, which is what Compose's isEnabled() tests.
 */

/** The text items a node publishes, Text and EditableText. */
private fun SemanticsNode.texts(): List<String> {
    val out = mutableListOf<String>()
    config.getOrNull(SemanticsProperties.Text)?.forEach { out += it.text }
    config.getOrNull(SemanticsProperties.EditableText)?.let { out += it.text }
    return out
}

/** null when the node is displayed, or the reason it is not, built from what we hold. */
private fun ComposeTestRule.notDisplayedBecause(node: SemanticsNode): String? {
    if (!node.layoutInfo.isPlaced) return "it is not placed"
    val window = node.boundsInWindow
    if (window.width <= 0f || window.height <= 0f) return "its clipped bounds in the window are " + window
    val roots = onAllNodes(isRoot()).fetchSemanticsNodes()
    if (roots.isEmpty()) return "there is no compose root to measure it against"
    val root = roots[0].boundsInRoot
    val vis = node.boundsInRoot.intersect(root)
    if (vis.width <= 0f || vis.height <= 0f) return "nothing of it is inside the root: bounds " + node.boundsInRoot + ", root " + root
    return null
}

internal fun ComposeTestRule.expectTagShown(tag: String, step: String, unmerged: Boolean = false) {
    val nodes = onAllNodesWithTag(tag, unmerged).fetchSemanticsNodes()
    if (nodes.size != 1) throw AssertionError("tag " + tag + " is " + nodes.size + " node(s), not one, so it cannot be shown; step: " + step)
    notDisplayedBecause(nodes[0])?.let { why -> throw AssertionError("tag " + tag + " is not displayed: " + why + "; step: " + step) }
}

internal fun ComposeTestRule.expectTextShown(text: String, step: String) {
    val nodes = onAllNodesWithText(text).fetchSemanticsNodes()
    if (nodes.size != 1) throw AssertionError("text '" + text + "' is " + nodes.size + " node(s), not one, so it cannot be shown; step: " + step)
    notDisplayedBecause(nodes[0])?.let { why -> throw AssertionError("text '" + text + "' is not displayed: " + why + "; step: " + step) }
}

internal fun ComposeTestRule.expectTagGone(tag: String, step: String, unmerged: Boolean = false) {
    val nodes = onAllNodesWithTag(tag, unmerged).fetchSemanticsNodes()
    if (nodes.isNotEmpty()) {
        throw AssertionError("tag " + tag + " is " + nodes.size + " node(s), so it is still on screen; step: " + step)
    }
}

internal fun ComposeTestRule.expectTextGone(text: String, step: String) {
    val nodes = onAllNodesWithText(text).fetchSemanticsNodes()
    if (nodes.isNotEmpty()) {
        throw AssertionError("text '" + text + "' is " + nodes.size + " node(s), so it is still on screen; step: " + step)
    }
}

/**
 * Fails when any two of [tags] are on the glass and their bounds overlap.
 *
 * Every "is it shown" assertion can pass while a dialog draws one block over another: the first 2.0 frames had the three income
 * figures lying across the currency note and the date row, and each of those tags was one node and displayed (run 50972118214).
 * Presence is not layout, so this compares where the nodes sit. Only displayed nodes are compared, since a tag scrolled out of the
 * window has no bounds and cannot collide with anything, and at least two must be displayed or the comparison proves nothing.
 */
/** Every node at or under this one, itself first. */
private fun androidx.compose.ui.semantics.SemanticsNode.withDescendants(): List<androidx.compose.ui.semantics.SemanticsNode> =
    listOf(this) + children.flatMap { it.withDescendants() }

/**
 * Fails when [tag] is narrower than [minDp].
 *
 * The floating label needs room the field does not always have: at 320dp a category field taking a third of a row left about 43dp
 * inside it while the label needs about 90dp at font scale 2.0 in Tajawal (Moneef's measurement, 22 Dec 2026). A clipped label and
 * an ellipsised one both satisfy every presence assertion, and only a width floor states the requirement plainly.
 */
internal fun ComposeTestRule.expectTagAtLeastWide(tag: String, minDp: Float, step: String) {
    val node = oneNodeWithTag(tag, step)
    val density = androidx.test.platform.app.InstrumentationRegistry.getInstrumentation()
        .targetContext.resources.displayMetrics.density
    val widthDp = node.boundsInWindow.width / density
    if (widthDp + 0.5f < minDp) {
        throw AssertionError("tag " + tag + " is " + widthDp + "dp wide and needs at least " + minDp + "dp; step: " + step)
    }
}

/**
 * Fails when anything under [tag] is drawn smaller than the size it measured itself at.
 *
 * Clipping is not intersection: a label cut by the edge above it overlaps nothing and passes every bounds comparison, which is how
 * the 2.0 dialog kept a cut category label through a case that was honest about intersection (main's read, 22 Dec 2026). A node
 * whose window bounds are smaller than its own size is being cut. Nodes entirely outside the window are skipped, so a row scrolled
 * out of sight is not reported as clipped - scroll it into view first when the question is about its layout.
 */
internal fun ComposeTestRule.expectNothingUnderIsClipped(tag: String, step: String) {
    val root = onAllNodesWithTag(tag, useUnmergedTree = true).fetchSemanticsNodes().firstOrNull()
        ?: throw AssertionError("no node with tag " + tag + ", so nothing can be checked for clipping; step: " + step)
    for (n in root.withDescendants().drop(1)) {
        val b = n.boundsInWindow
        if (b.width <= 0f || b.height <= 0f) continue
        if (b.height + 0.5f < n.size.height || b.width + 0.5f < n.size.width) {
            throw AssertionError(
                "something under " + tag + " is clipped: it measures " + n.size + " and only " + b + " is drawn" +
                    (n.config.getOrNull(androidx.compose.ui.semantics.SemanticsProperties.Text)?.let { " (text " + it.joinToString { t -> t.text } + ")" } ?: "") +
                    "; step: " + step,
            )
        }
    }
}

internal fun ComposeTestRule.expectNoOverlappingTags(tags: List<String>, step: String) {
    val shown = tags.mapNotNull { tag ->
        val node = onAllNodesWithTag(tag).fetchSemanticsNodes().firstOrNull() ?: return@mapNotNull null
        val b = node.boundsInWindow
        if (b.width <= 0f || b.height <= 0f) null else Pair(tag, b)
    }
    if (shown.size < 2) throw AssertionError("only " + shown.size + " of " + tags.size + " tag(s) are displayed, so nothing here can be compared; step: " + step)
    for (i in shown.indices) for (j in i + 1 until shown.size) {
        val one = shown[i]
        val two = shown[j]
        val over = one.second.intersect(two.second)
        if (over.width > 0f && over.height > 0f) throw AssertionError(
            "tag " + one.first + " at " + one.second + " and tag " + two.first + " at " + two.second + " overlap by " + over + "; step: " + step,
        )
    }
}

internal fun ComposeTestRule.expectTagExists(tag: String, step: String, unmerged: Boolean = false) {
    val nodes = onAllNodesWithTag(tag, unmerged).fetchSemanticsNodes()
    if (nodes.size != 1) throw AssertionError("tag " + tag + " is " + nodes.size + " node(s), not one; step: " + step)
}

internal fun ComposeTestRule.expectTextExists(text: String, step: String) {
    val nodes = onAllNodesWithText(text).fetchSemanticsNodes()
    if (nodes.size != 1) throw AssertionError("text '" + text + "' is " + nodes.size + " node(s), not one; step: " + step)
}

internal fun ComposeTestRule.expectTextContains(tag: String, needle: String, step: String, substring: Boolean = true, unmerged: Boolean = false) {
    val node = oneNodeWithTag(tag, step, unmerged)
    val found = node.texts()
    val ok = found.any { if (substring) it.contains(needle) else it == needle }
    if (!ok) {
        throw AssertionError("tag " + tag + " does not " + (if (substring) "contain '" else "equal '") + needle + "'; its text is " + found + "; step: " + step)
    }
}

internal fun ComposeTestRule.expectTextIs(tag: String, exact: String, step: String, unmerged: Boolean = false) {
    val node = oneNodeWithTag(tag, step, unmerged)
    val found = node.texts()
    if (found.sorted() != listOf(exact).sorted()) {
        throw AssertionError("tag " + tag + " is " + found + ", not '" + exact + "'; step: " + step)
    }
}

internal fun ComposeTestRule.expectEnabled(tag: String, step: String) {
    val node = oneNodeWithTag(tag, step)
    if (node.config.contains(Disabled)) throw AssertionError("tag " + tag + " is disabled; step: " + step)
}

internal fun ComposeTestRule.expectDisabled(tag: String, step: String) {
    val node = oneNodeWithTag(tag, step)
    if (!node.config.contains(Disabled)) throw AssertionError("tag " + tag + " is enabled, and this case needs it disabled; step: " + step)
}
