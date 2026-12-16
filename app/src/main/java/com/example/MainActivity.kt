package com.example

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.lifecycle.ViewModelProvider.AndroidViewModelFactory.Companion.APPLICATION_KEY
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.example.data.ai.SmartCaptureRepository
import com.example.data.calendar.DeviceCalendarRepository
import com.example.data.calendar.GoogleCalendarRepository
import com.example.data.firebase.authStateFlow
import com.example.data.firebase.configureAppCheck
import com.example.data.integrations.DailyContextRepository
import com.example.data.pc.GoogleSheetsRepository
import com.example.data.pc.GoogleTasksRepository
import com.example.data.repository.PulsoRepository
import com.example.ui.PulsoAppShell
import com.example.ui.PulsoViewModel
import com.example.ui.screens.AuthScreen
import com.example.ui.theme.PulsoTheme
import com.google.firebase.Firebase
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.auth
import com.google.firebase.firestore.FirebaseFirestore

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        // STEP 1: Configure App Check with launch intent before any UI, ViewModel, or Firebase call
        configureAppCheck(this, intent)

        // STEP 2: Enable dark AMOLED edge-to-edge system bars
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT),
        )

        setContent {
            PulsoTheme {
                AppNavigation()
            }
        }
    }
}

@Composable
fun AppNavigation(auth: FirebaseAuth = Firebase.auth) {
    val currentUser by auth.authStateFlow()
        .collectAsStateWithLifecycle(initialValue = auth.currentUser)

    val user = currentUser
    if (user == null) {
        AuthScreen(onAuthSuccess = { /* AuthStateListener updates currentUser reactively */ })
    } else {
        key(user.uid) {
            val viewModel: PulsoViewModel = viewModel(
                key = user.uid,
                factory = viewModelFactory {
                    initializer {
                        val app = checkNotNull(this[APPLICATION_KEY]) {
                            "APPLICATION_KEY missing from CreationExtras"
                        }
                        val dbId = app.getString(R.string.firestore_database_id)
                        val db = FirebaseFirestore.getInstance(dbId)
                        PulsoViewModel(
                            appContext = app.applicationContext,
                            repository = PulsoRepository(db = db, auth = auth),
                            calendarRepository = GoogleCalendarRepository(app.applicationContext),
                            deviceCalendarRepository = DeviceCalendarRepository(app.applicationContext),
                            smartCaptureRepository = SmartCaptureRepository(),
                            dailyContextRepository = DailyContextRepository(app.applicationContext),
                            googleTasksRepository = GoogleTasksRepository(app.applicationContext),
                            googleSheetsRepository = GoogleSheetsRepository(app.applicationContext),
                            currentUserId = user.uid,
                            userDisplayName = user.displayName ?: user.email ?: "Usuario",
                            userEmail = user.email.orEmpty(),
                        )
                    }
                },
            )
            PulsoAppShell(viewModel = viewModel)
        }
    }
}
