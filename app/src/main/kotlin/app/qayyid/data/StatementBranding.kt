package app.qayyid.data

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Typeface
import app.qayyid.R

/**
 * Logo and font used by the statement files. Loaded once from the app resources ([init], called by the Application);
 * without it (a unit test, or before start) the statements still work with the system font and no picture.
 */
object StatementBranding {
    @Volatile var logo: Bitmap? = null; private set
    /** The logo as a small PNG (64 px) for the Excel file. */
    @Volatile var logoPng: ByteArray? = null; private set
    @Volatile var regular: Typeface? = null; private set
    @Volatile var bold: Typeface? = null; private set

    fun init(ctx: Context) {
        try {
            val full = BitmapFactory.decodeResource(ctx.resources, R.drawable.logo_icon)
            if (full != null) {
                logo = Bitmap.createScaledBitmap(full, 128, (128f * full.height / full.width).toInt().coerceAtLeast(1), true)
                val small = Bitmap.createScaledBitmap(full, 64, (64f * full.height / full.width).toInt().coerceAtLeast(1), true)
                logoPng = java.io.ByteArrayOutputStream().also { small.compress(Bitmap.CompressFormat.PNG, 100, it) }.toByteArray()
            }
        } catch (_: Throwable) { logo = null; logoPng = null }
        try {
            regular = ctx.resources.getFont(R.font.tajawal_regular)
            bold = ctx.resources.getFont(R.font.tajawal_bold)
        } catch (_: Throwable) { regular = null; bold = null }
    }
}
