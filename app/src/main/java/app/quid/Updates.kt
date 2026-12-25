package app.quid

import android.content.Context
import android.content.Intent
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import app.quid.core.Shop
import app.quid.core.Update
import java.io.File

/** The copy of Quid that's running, for passing on to phones with an older one. */
class OwnShop(context: Context) : Shop {
    private val packages = context.packageManager
    private val name = context.packageName
    private val me: PackageInfo = packages.getPackageInfo(name, 0)
    override val build = me.longVersionCode.toInt()
    override val version = me.versionName.orEmpty()
    override val dir = File(context.filesDir, "updates")

    // An app that's installed in several parts can't be passed on as one file. Quid never is.
    override fun file() = me.applicationInfo?.takeIf { it.splitSourceDirs.isNullOrEmpty() }?.sourceDir?.let(::File)?.takeIf { it.canRead() }

    override fun check(file: File, build: Int): String? {
        val new = packages.getPackageArchiveInfo(file.path, PackageManager.GET_SIGNING_CERTIFICATES)
        if (new == null || new.packageName != name || new.longVersionCode != build.toLong()) return "That wasn’t really Quid, so it’s been thrown away."
        // Android checks this again before it installs anything, so nothing's lost if it can't be read here.
        val theirs = signers(new)
        val mine = signers(packages.getPackageInfo(name, PackageManager.GET_SIGNING_CERTIFICATES))
        return if (theirs.isNotEmpty() && theirs != mine) "It was signed by somebody else, so it’s been thrown away." else null
    }

    private fun signers(info: PackageInfo) = info.signingInfo?.apkContentsSigners.orEmpty().map { it.toCharsString() }.toSet()
}

/** Android's own question about whether to update Quid. */
fun installer(context: Context, file: File): Intent = Intent(Intent.ACTION_VIEW)
    .setDataAndType(FileProvider.getUriForFile(context, "app.quid.updates", file), "application/vnd.android.package-archive")
    .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)

/** Offers the new version that somebody else's phone has, shows it arriving, and then installs it. */
@Composable
fun Updating(update: Update?, onGet: () -> Unit, onStop: () -> Unit) {
    val context = LocalContext.current
    fun install(file: File) { runCatching { context.startActivity(installer(context, file)) } }
    // What they've said no to, so that it isn't asked twice.
    var later by remember { mutableStateOf<Pair<Int, Update.Stage>?>(null) }
    var getting by remember { mutableStateOf(false) }
    LaunchedEffect(update?.stage, update?.build) {
        if (update?.stage == Update.Stage.GETTING) getting = true
        // They've already said yes, so it goes straight to Android's question.
        else if (update?.stage == Update.Stage.READY && getting) { getting = false; Feel.right(1); install(update.file!!) }
    }
    if (update == null || later == update.build to update.stage) return
    val no = { later = update.build to update.stage }
    val theirs = if (update.from.isEmpty()) "the other phone" else "${update.from}’s phone"
    when (update.stage) {
        Update.Stage.OFFERED -> Ask(
            "There’s a new version of Quid", "Get it", onGet, "Not now", no,
            "${theirs.replaceFirstChar(Char::uppercase)} has version ${update.version}. It comes straight from there over Bluetooth, and usually takes a minute or two. Your settings and the questions you’ve seen stay as they are.",
        )
        Update.Stage.GETTING, Update.Stage.WAITING -> {
            val view = LocalView.current
            DisposableEffect(Unit) { view.keepScreenOn = true; onDispose { view.keepScreenOn = false } }
            AlertDialog(
                onDismissRequest = {},
                title = { Text(if (update.stage == Update.Stage.WAITING) "Lost the connection" else "Getting the new version") },
                text = {
                    Column {
                        val share = if (update.needed > 0) update.got / update.needed.toFloat() else 0f
                        LinearProgressIndicator({ share }, Modifier.fillMaxWidth().height(10.dp), color = LocalTone.current.ink, trackColor = LocalTone.current.ink.copy(alpha = 0.15f), gapSize = 0.dp, drawStopIndicator = {})
                        Text(
                            when {
                                update.stage == Update.Stage.WAITING -> "It’ll carry on when the phones find each other. If they don’t, join the game again."
                                update.needed == 0L -> "Working out what’s new…"
                                else -> "${megabytes(update.got)} of ${megabytes(update.needed)} MB. Stay near $theirs, and keep Quid open."
                            },
                            Modifier.padding(top = 14.dp),
                        )
                    }
                },
                confirmButton = { QuietButton("Stop", onClick = onStop) },
            )
        }
        Update.Stage.READY -> Ask(
            "The new version is ready", "Install", { install(update.file!!) }, "Later", no,
            "Android will ask if you want to update Quid. The first time, it also asks you to allow Quid to install apps.",
        )
        Update.Stage.FAILED -> Ask("That didn’t work", "Try again", onGet, "Not now", no, update.problem.orEmpty())
    }
}

private fun megabytes(bytes: Long) = "%.1f".format(bytes / 1e6)

@Composable
private fun Ask(title: String, yes: String, onYes: () -> Unit, no: String, onNo: () -> Unit, about: String) = AlertDialog(
    onDismissRequest = onNo,
    title = { Text(title, Modifier.semantics { liveRegion = LiveRegionMode.Polite }) },
    text = { Text(about) },
    confirmButton = { QuietButton(yes, onClick = onYes) },
    dismissButton = { QuietButton(no, onClick = onNo) },
)
