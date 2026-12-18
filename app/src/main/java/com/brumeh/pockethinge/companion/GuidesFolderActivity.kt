package com.brumeh.pockethinge.companion

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.result.contract.ActivityResultContracts
import com.brumeh.pockethinge.PocketHingeApp

/**
 * The system folder picker for the panel's guides folder, opened on the top screen (the panel can't
 * show an activity without taking the controller). No window of its own; closes with the picker.
 */
class GuidesFolderActivity : ComponentActivity() {
    private val pick = registerForActivityResult(ActivityResultContracts.OpenDocumentTree()) { tree ->
        if (tree != null) (application as PocketHingeApp).companion.setGuidesFolder(tree)
        finish()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (savedInstanceState == null) runCatching { pick.launch(null) }.onFailure { finish() }
    }
}
