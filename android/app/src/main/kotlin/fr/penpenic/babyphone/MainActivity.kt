package fr.penpenic.babyphone

import android.app.PictureInPictureParams
import android.content.res.Configuration
import android.os.Build
import android.os.Bundle
import android.util.Rational
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.collectAsStateWithLifecycle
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
        enableEdgeToEdge()
        lifecycleScope.launch {
            parentVideoChanges().collect { val _ = runCatching { setPictureInPictureParams(pictureInPictureParams()) } }
        }
        setContent {
            BabyphoneTheme {
                if (inPictureInPicture) {
                    ParentPictureInPicture()
                } else {
                    val state by roleViewModel.state.collectAsStateWithLifecycle()
                    BabyphoneRoot(state = state, onRoleChosen = roleViewModel::choose)
                }
            }
        }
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

/**
 * Thème sombre par défaut la nuit : fond presque noir et couleurs chaudes, pour éclairer le moins
 * possible la chambre. Les couleurs dynamiques (Material You) sont volontairement ignorées.
 */
@Composable
private fun BabyphoneTheme(content: @Composable () -> Unit) {
    val dark = darkColorScheme(
        primary = Color(0xFFFFB86B),
        onPrimary = Color(0xFF3A2000),
        primaryContainer = Color(0xFF5A3A12),
        onPrimaryContainer = Color(0xFFFFDDB8),
        secondaryContainer = Color(0xFF3A3448),
        onSecondaryContainer = Color(0xFFE8DEF8),
        tertiaryContainer = Color(0xFF5C2B2B),
        onTertiaryContainer = Color(0xFFFFDAD6),
        background = Color(0xFF0F0E13),
        surface = Color(0xFF0F0E13),
        surfaceContainer = Color(0xFF1A1820),
        surfaceContainerLow = Color(0xFF16141B),
        surfaceContainerHighest = Color(0xFF2A2732),
    )
    val light = lightColorScheme(
        primary = Color(0xFF8A4B00),
        primaryContainer = Color(0xFFFFDCC0),
        secondaryContainer = Color(0xFFE9DEF8),
        tertiaryContainer = Color(0xFFFFDAD6),
    )
    MaterialTheme(colorScheme = if (isSystemInDarkTheme()) dark else light, content = content)
}

@Composable
private fun BabyphoneRoot(state: RoleUiState, onRoleChosen: (Role?) -> Unit) {
    val context = LocalContext.current
    var confirmChange by remember { mutableStateOf(false) }
    Scaffold { padding ->
        Box(Modifier.fillMaxSize().padding(padding)) {
            when (state) {
                RoleUiState.Loading -> Unit
                is RoleUiState.Ready -> when (state.role) {
                    null -> RoleSelectionScreen(onRoleChosen = onRoleChosen)
                    Role.BABY -> Column {
                        ChangeRole { confirmChange = true }
                        BabyScreen()
                    }
                    Role.PARENT -> Column {
                        ChangeRole { confirmChange = true }
                        ParentScreen()
                    }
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

@Composable
private fun ChangeRole(onClick: () -> Unit) {
    Box(Modifier.fillMaxWidth()) {
        // Version installée : à comparer avec la dernière release GitHub et avec l'autre téléphone.
        Text(
            stringResource(R.string.app_version, BuildConfig.VERSION_NAME),
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.align(Alignment.CenterStart).padding(start = 16.dp),
        )
        TextButton(onClick = onClick, modifier = Modifier.align(Alignment.TopEnd)) {
            Text(stringResource(R.string.role_change), style = MaterialTheme.typography.labelMedium)
        }
    }
}
