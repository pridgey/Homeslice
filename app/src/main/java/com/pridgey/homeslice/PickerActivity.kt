package com.pridgey.homeslice

import android.content.ClipData
import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import com.pridgey.homeslice.log.EventLog
import com.pridgey.homeslice.ui.LauncherTheme
import com.pridgey.homeslice.ui.MediaPickerDialog

/**
 * Lets other apps use Homeslice's photo and video picker. Apps that ask Android to "pick a file"
 * (ACTION_GET_CONTENT) or "pick an item" (ACTION_PICK) for images or videos can open this;
 * choose Homeslice and "Always" to make it the default for them. Apps using Android's newer
 * built-in photo picker can't be redirected: Android reserves that one for itself.
 */
class PickerActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        val requested = buildList {
            intent.type?.let(::add)
            intent.getStringArrayExtra(Intent.EXTRA_MIME_TYPES)?.let(::addAll)
        }.map { it.lowercase() }
        val anything = requested.isEmpty() || requested.any { it == "*/*" }
        val images = anything || requested.any { it.startsWith("image/") }
        val videos = anything || requested.any { it.startsWith("video/") }
        val multiple = intent.getBooleanExtra(Intent.EXTRA_ALLOW_MULTIPLE, false)
        EventLog.log(EventLog.Tag.LIFE, "picker opened by ${callingPackage ?: referrer?.host ?: "another app"}: ${intent.action} $requested multiple=$multiple")
        setContent {
            LauncherTheme {
                MediaPickerDialog(
                    images = images,
                    videos = videos,
                    multiple = multiple,
                    showOtherApps = false,
                    onPicked = { uris ->
                        if (uris.isEmpty()) {
                            setResult(RESULT_CANCELED)
                        } else {
                            val result = Intent().setData(uris.first()).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                            if (uris.size > 1 || multiple) {
                                val clip = ClipData.newRawUri(null, uris.first())
                                uris.drop(1).forEach { clip.addItem(ClipData.Item(it)) }
                                result.clipData = clip
                            }
                            setResult(RESULT_OK, result)
                        }
                        finish()
                    },
                    onDismiss = {
                        setResult(RESULT_CANCELED)
                        finish()
                    },
                )
            }
        }
    }
}
