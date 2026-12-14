package fr.penpenic.babyphone

import android.app.PictureInPictureParams
import android.content.res.Configuration
import android.os.Build
import android.os.Bundle
import android.util.Rational
import android.graphics.Color as AndroidColor
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import fr.penpenic.babyphone.core.data.BabyphoneStore
import fr.penpenic.babyphone.core.data.ThemeMode
import fr.penpenic.babyphone.core.ui.theme.BabyphoneTheme
import kotlinx.coroutines.delay
import java.time.LocalTime
import fr.penpenic.babyphone.feature.baby.BabyMonitorService
import fr.penpenic.babyphone.feature.baby.BabyScreen
import fr.penpenic.babyphone.feature.parent.ParentListenService
import fr.penpenic.babyphone.feature.parent.ParentPictureInPicture
import fr.penpenic.babyphone.feature.parent.ParentScreen
import fr.penpenic.babyphone.feature.parent.parentVideoActive
import fr.penpenic.babyphone.feature.parent.parentVideoChanges
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.launch
import fr.penpenic.babyphone.role.Role
import fr.penpenic.babyphone.role.RoleSelectionScreen
import fr.penpenic.babyphone.role.RoleUiState
import fr.penpenic.babyphone.role.RoleRepository
import fr.penpenic.babyphone.role.RoleViewModel

class MainActivity : ComponentActivity() {

    private val roleViewModel: RoleViewModel by viewModels {
        viewModelFactory { initializer { RoleViewModel(RoleRepository(applicationContext)) } }
    }

    /** Fenêtre « image dans l'image » : la vidéo du bébé reste visible par-dessus les autres applications. */
    private var inPictureInPicture by mutableStateOf(false)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        applySystemBars(night = true)
        lifecycleScope.launch {
            parentVideoChanges().collect { val _ = runCatching { setPictureInPictureParams(pictureInPictureParams()) } }
        }
        setContent {
            val state by roleViewModel.state.collectAsStateWithLifecycle()
            val config by remember { BabyphoneStore.get(applicationContext).config }.collectAsStateWithLifecycle(initialValue = null)
            val systemDark = isSystemInDarkTheme()
            // Réévalué chaque minute : le thème automatique passe en Nuit à 20 h et en sort à 7 h.
            val hour by produceState(LocalTime.now().hour) {
                while (true) {
                    delay(60_000)
                    value = LocalTime.now().hour
                }
            }
            // Le téléphone bébé vit dans la chambre : toujours en thème Nuit, quel que soit le réglage.
            val night = (state as? RoleUiState.Ready)?.role == Role.BABY || when (config?.themeMode ?: ThemeMode.AUTO) {
                ThemeMode.NIGHT -> true
                ThemeMode.SYSTEM -> systemDark
                ThemeMode.AUTO -> systemDark || hour >= NIGHT_FROM || hour < NIGHT_UNTIL
            }
            LaunchedEffect(night) { applySystemBars(night) }
            BabyphoneTheme(night = night) {
                if (inPictureInPicture) {
                    ParentPictureInPicture()
                } else {
                    BabyphoneRoot(state = state, onRoleChosen = roleViewModel::choose)
                }
            }
        }
    }

    /** Barres système transparentes, icônes claires sur le thème Nuit, sombres sur le thème Jour. */
    private fun applySystemBars(night: Boolean) {
        val style = if (night) SystemBarStyle.dark(AndroidColor.TRANSPARENT) else SystemBarStyle.light(AndroidColor.TRANSPARENT, AndroidColor.TRANSPARENT)
        enableEdgeToEdge(statusBarStyle = style, navigationBarStyle = style)
    }

    private fun pictureInPictureParams(): PictureInPictureParams {
        val builder = PictureInPictureParams.Builder().setAspectRatio(Rational(4, 3))
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) builder.setAutoEnterEnabled(parentVideoActive())
        return builder.build()
    }

    override fun onResume() {
        super.onResume()
        val _ = runCatching { setPictureInPictureParams(pictureInPictureParams()) }
    }

    // Avant Android 12, l'entrée automatique n'existe pas : on la déclenche en quittant l'application.
    override fun onUserLeaveHint() {
        super.onUserLeaveHint()
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S && parentVideoActive()) {
            val _ = runCatching { enterPictureInPictureMode(pictureInPictureParams()) }
        }
    }

    override fun onPictureInPictureModeChanged(isInPictureInPictureMode: Boolean, newConfig: Configuration) {
        super.onPictureInPictureModeChanged(isInPictureInPictureMode, newConfig)
        inPictureInPicture = isInPictureInPictureMode
    }
}

@Composable
private fun BabyphoneRoot(state: RoleUiState, onRoleChosen: (Role?) -> Unit) {
    val context = LocalContext.current
    var confirmChange by remember { mutableStateOf(false) }
    Scaffold(containerColor = MaterialTheme.colorScheme.background) { padding ->
        Box(Modifier.fillMaxSize().padding(padding)) {
            when (state) {
                RoleUiState.Loading -> Unit
                is RoleUiState.Ready -> when (state.role) {
                    null -> RoleSelectionScreen(onRoleChosen = onRoleChosen)
                    Role.BABY -> BabyScreen(onChangeRole = { confirmChange = true })
                    Role.PARENT -> ParentScreen(onChangeRole = { confirmChange = true })
                }
            }
        }
    }
    if (confirmChange) {
        AlertDialog(
            onDismissRequest = { confirmChange = false },
            title = { Text(stringResource(R.string.role_change)) },
            text = { Text(stringResource(R.string.role_change_confirm)) },
            confirmButton = {
                TextButton(onClick = {
                    confirmChange = false
                    BabyMonitorService.stop(context)
                    ParentListenService.stop(context)
                    onRoleChosen(null)
                }) { Text(stringResource(R.string.role_change)) }
            },
            dismissButton = { TextButton(onClick = { confirmChange = false }) { Text(stringResource(R.string.role_cancel)) } },
        )
    }
}

/** Thème automatique : Nuit de 20 h à 7 h. */
private const val NIGHT_FROM = 20
private const val NIGHT_UNTIL = 7
