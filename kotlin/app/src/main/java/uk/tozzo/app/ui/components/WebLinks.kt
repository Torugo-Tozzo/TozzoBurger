package uk.tozzo.app.ui.components

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.core.net.toUri
import uk.tozzo.app.BuildConfig
import uk.tozzo.app.R

/** Opens [path] of the Tozzo website in the browser. */
fun Context.openWebPath(path: String) {
    val intent = Intent(Intent.ACTION_VIEW, (BuildConfig.WEB_BASE_URL + path).toUri())
    intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    try {
        startActivity(intent)
    } catch (_: ActivityNotFoundException) {
        // no browser installed: nothing to open
    }
}

/**
 * Lets the driver pick the maps app (Google Maps, Waze...) for [query]; without one, the Google Maps site. The
 * chooser shows every time: `geo:` has no default to remember by mistake.
 */
fun Context.openNavigation(query: String) {
    val target = Uri.encode(query)
    val intent = Intent(Intent.ACTION_VIEW, "geo:0,0?q=$target".toUri())
    if (intent.resolveActivity(packageManager) == null) {
        openUrl("https://www.google.com/maps/dir/?api=1&destination=$target")
        return
    }
    val chooser = Intent.createChooser(intent, getString(R.string.navigate_title))
    startActivity(chooser.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
}

/** "Navegar": opens the address in the maps app. */
@Composable
fun NavigateButton(
    query: String,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    TozzoButton(
        stringResource(R.string.navigate),
        { context.openNavigation(query) },
        modifier,
        variant = ButtonVariant.Outline,
    )
}

/** Opens an absolute [url] (a download, say) in whatever handles it. */
fun Context.openUrl(url: String) {
    try {
        startActivity(Intent(Intent.ACTION_VIEW, url.toUri()).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    } catch (_: ActivityNotFoundException) {
        // no browser installed: nothing to open
    }
}
