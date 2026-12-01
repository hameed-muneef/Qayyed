package app.qayyid.data

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Typeface
import app.qayyid.R

/**
 * Logo and font used by the statement files. Loaded once, lazily, on first read (see [ensure]); the Application only
 * hands over its context ([attach]). Without a context (a unit test) the statements still work with the system font and no
 * picture.
 */
object StatementBranding {
    @Volatile private var appCtx: Context? = null
    @Volatile private var loaded = false
    @Volatile private var logoV: Bitmap? = null
    @Volatile private var logoPngV: ByteArray? = null
    @Volatile private var regularV: Typeface? = null
    @Volatile private var boldV: Typeface? = null

    /** Remembers the application context only: nothing is decoded or read here, so process start stays free. */
    fun attach(c: Context) { if (appCtx == null) appCtx = c.applicationContext }

    // Read through getters so the load happens on first use, on whichever thread builds a statement. Decoding the logo, two
    // scaled bitmaps, a PNG compress and two font loads used to run in Application.onCreate, which is also the process start
    // of the 09:00 reminder alarm and the boot receiver: work done while the phone was otherwise idle, for a statement that
    // might never be built. It now costs nothing until a statement is actually built, and never on the main thread.
    val logo: Bitmap? get() { ensure(); return logoV }
    /** The logo as a small PNG (64 px) for the Excel file. */
    val logoPng: ByteArray? get() { ensure(); return logoPngV }
    val regular: Typeface? get() { ensure(); return regularV }
    val bold: Typeface? get() { ensure(); return boldV }

    @Synchronized fun ensure() {
        if (loaded) return
        loaded = true
        val ctx = appCtx ?: return
        try {
            val full = BitmapFactory.decodeResource(ctx.resources, R.drawable.logo_icon)
            if (full != null) {
                logoV = Bitmap.createScaledBitmap(full, 128, (128f * full.height / full.width).toInt().coerceAtLeast(1), true)
                val small = Bitmap.createScaledBitmap(full, 64, (64f * full.height / full.width).toInt().coerceAtLeast(1), true)
                logoPngV = java.io.ByteArrayOutputStream().also { small.compress(Bitmap.CompressFormat.PNG, 100, it) }.toByteArray()
            }
        } catch (_: Throwable) { logoV = null; logoPngV = null }
        try {
            regularV = ctx.resources.getFont(R.font.tajawal_regular)
            boldV = ctx.resources.getFont(R.font.tajawal_bold)
        } catch (_: Throwable) { regularV = null; boldV = null }
    }
}
