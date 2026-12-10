package app.qayyid

import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.layout.boundsInParent
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.junit4.ComposeTestRule
import androidx.compose.ui.test.TouchInjectionScope
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeDown
import androidx.compose.ui.test.swipeUp
import androidx.compose.ui.text.AnnotatedString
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
 * count and the step in the message, and then the semantics action itself, invoked deliberately on main, which is the thread
 * Compose invokes it on (Actions.kt:626 -> testOwner.runOnUiThread). No Compose call on these paths can build a message.
 *
 * What this trades, on purpose. A tap is hit-tested and an action is not, so a node an overlay covers would still be "tapped"
 * here. The gates for that stay where they were: the harness waits for the node to be placed and enabled before it taps, and the
 * places that must not tap through a scrim use the system back key instead (see closeSheet in ScreensTest).
 *
 * A swipe is the one exception: it is raw input with no semantics action to invoke, so Compose's injector is the only way to make
 * one. swipeOnRoot counts the roots first and fails with our own line when there is not exactly one, so the injector's own fetch
 * has nothing left to fail on but a race.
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

/**
 * Taps a node we already hold by invoking its own OnClick action on main.
 *
 * A real tap on a disabled node, or on one with no click handler, is swallowed: nothing happens and nothing is reported. That is
 * kept here, because two cases in the suite depend on it (SharedBoxScreenTest taps a disabled send button and then checks that
 * nothing opened). What is not swallowed is the count: zero nodes or several is our own line, because acting on the first of
 * several would be a guess.
 */
internal fun ComposeTestRule.tapNode(node: SemanticsNode, what: String, step: String) {
    if (node.config.contains(SemanticsProperties.Disabled)) {
        android.util.Log.w("QAYYID_CLICK", what + ": the node is disabled, so the tap was swallowed as a real one would be; step: " + step)
        return
    }
    val click = node.config.getOrNull(SemanticsActions.OnClick)
    if (click == null) {
        android.util.Log.w("QAYYID_CLICK", what + ": the node publishes no OnClick action, so the tap was swallowed as a real one would be; step: " + step)
        return
    }
    runOnIdle { click.action?.invoke() }
}

/** Taps the one node carrying [tag]. */
internal fun ComposeTestRule.tapTag(tag: String, step: String) = tapNode(oneNodeWithTag(tag, step), "tag " + tag, step)

/** Taps the first of the nodes carrying [tag]. */
internal fun ComposeTestRule.tapFirstTag(tag: String, step: String) = tapNode(firstNodeWithTag(tag, step), "tag " + tag, step)

/** Taps the one node whose text is [text]. */
internal fun ComposeTestRule.tapText(text: String, step: String) {
    val nodes = onAllNodesWithText(text).fetchSemanticsNodes()
    if (nodes.size != 1) {
        throw AssertionError("text '" + text + "' is " + nodes.size + " node(s), not one, so nothing was tapped; step: " + step)
    }
    tapNode(nodes[0], "text '" + text + "'", step)
}

/** Taps the first of the nodes whose text is [text]. */
internal fun ComposeTestRule.tapFirstText(text: String, step: String) {
    val nodes = onAllNodesWithText(text).fetchSemanticsNodes()
    if (nodes.isEmpty()) throw AssertionError("no node with text '" + text + "', so nothing was tapped; step: " + step)
    tapNode(nodes[0], "text '" + text + "'", step)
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
