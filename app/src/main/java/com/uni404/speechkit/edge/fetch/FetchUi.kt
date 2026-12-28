package com.uni404.speechkit.edge.fetch

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

/** The Edge Drawer's Fetch view. Kept by the service, so it outlives the drawer closing. */
class FetchUi {
    var open by mutableStateOf(false)
    var input by mutableStateOf("")
    var editing by mutableStateOf(false)
    var plan by mutableStateOf<List<FetchItem>>(emptyList())
    var running by mutableStateOf(false)
    var progress by mutableStateOf<String?>(null)
    var log by mutableStateOf<List<String>>(emptyList())
    /** Set while a page waits for the person (sign-in, human check): the line to show. */
    var needsYou by mutableStateOf<String?>(null)
    var showing by mutableStateOf(false)
    /** The text to paste. Cleared only by Clear or by a new fetch's result. */
    var bundle by mutableStateOf<String?>(null)
    var bundleItems by mutableStateOf(0)
    var note by mutableStateOf<String?>(null)
    var pasting by mutableStateOf(false)
    /** A paste stopped part-way: say so and offer Copy first. */
    var pasteStuck by mutableStateOf(false)
}
