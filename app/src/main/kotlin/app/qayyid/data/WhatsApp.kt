package app.qayyid.data

/**
 * The only two packages a WhatsApp send may go to. One list, shared by every place the app sends to WhatsApp, so a second
 * app can never slip in through a copy that was not updated, and so the app never opens the all-apps chooser while telling
 * the merchant his file goes to WhatsApp.
 */
object WhatsApp {
    val PACKAGES = listOf("com.whatsapp", "com.whatsapp.w4b")
}
