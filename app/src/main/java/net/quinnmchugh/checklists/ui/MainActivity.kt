package net.quinnmchugh.checklists.ui

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import net.quinnmchugh.checklists.ChecklistApp

/** The only window of the app. */
class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val factory = viewModelFactory { initializer { ChecklistViewModel(ChecklistApp.of(this@MainActivity)) } }
        setContent {
            ChecklistTheme { ChecklistScreens(viewModel(factory = factory)) }
        }
    }
}
