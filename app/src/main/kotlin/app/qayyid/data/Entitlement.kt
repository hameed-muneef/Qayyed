package app.qayyid.data

/**
 * What the plan allows. The licence verifier is not built yet, so this is a fixed stand-in: everyone is on the free plan.
 * Free = the country currency only (plus currencies the books already use). Extra currencies are Pro (owner, Telegram 33058559).
 */
object Entitlement {
    var pro: Boolean = false
}
