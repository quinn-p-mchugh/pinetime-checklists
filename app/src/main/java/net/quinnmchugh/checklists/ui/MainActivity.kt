package net.quinnmchugh.checklists.ui

import android.content.Context
import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import net.quinnmchugh.checklists.ChecklistApp

/** The only window of the app. */
class MainActivity : ComponentActivity() {
    /** The list to open because someone tapped a widget, or null. */
    private var requestedList by mutableStateOf<String?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // After a restart, the page that was open comes back instead
        if (savedInstanceState == null) requestedList = intent.getStringExtra(LIST)
        enableEdgeToEdge()
        val factory = viewModelFactory { initializer { ChecklistViewModel(ChecklistApp.of(this@MainActivity)) } }
        setContent {
            ChecklistTheme {
                ChecklistScreens(viewModel(factory = factory), requestedList, onListOpened = { requestedList = null })
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        requestedList = intent.getStringExtra(LIST)
    }

    companion object {
        private const val LIST = "list"

        /** Creates an intent that opens the app, with a list if there is a name. */
        fun intent(context: Context, list: String?): Intent =
            Intent(context, MainActivity::class.java).putExtra(LIST, list)
    }
}
