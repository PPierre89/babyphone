package fr.penpenic.babyphone.role

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role as SemanticsRole
import androidx.compose.ui.unit.dp
import fr.penpenic.babyphone.R
import fr.penpenic.babyphone.core.ui.Aide
import fr.penpenic.babyphone.core.ui.BabyphoneIcons
import fr.penpenic.babyphone.core.ui.BabyphoneMark
import fr.penpenic.babyphone.core.ui.theme.Babyphone

/** Premier écran : à quoi servira ce téléphone. Deux grandes réponses ; toucher une carte choisit. */
@Composable
fun RoleSelectionScreen(onRoleChosen: (Role) -> Unit, modifier: Modifier = Modifier) {
    Column(
        modifier = modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp, vertical = 24.dp),
        verticalArrangement = Arrangement.spacedBy(28.dp),
    ) {
        Spacer(Modifier.size(24.dp))
        Column(verticalArrangement = Arrangement.spacedBy(20.dp)) {
            BabyphoneMark(size = 56.dp)
            Text(stringResource(R.string.role_title), style = MaterialTheme.typography.displaySmall.copy(fontWeight = MaterialTheme.typography.headlineLarge.fontWeight))
        }
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            RoleCard(stringResource(R.string.role_baby), stringResource(R.string.role_baby_desc), onClick = { onRoleChosen(Role.BABY) }) {
                BabyphoneMark(size = 40.dp)
            }
            RoleCard(stringResource(R.string.role_parent), stringResource(R.string.role_parent_desc), onClick = { onRoleChosen(Role.PARENT) }) {
                Icon(BabyphoneIcons.Ecoute, contentDescription = null, tint = Babyphone.colors.encre, modifier = Modifier.size(32.dp))
            }
        }
        Aide(stringResource(R.string.role_footer))
    }
}

@Composable
private fun RoleCard(title: String, description: String, onClick: () -> Unit, signe: @Composable () -> Unit) {
    val colors = Babyphone.colors
    Row(
        Modifier
            .fillMaxWidth()
            .clip(MaterialTheme.shapes.large)
            .background(colors.surface)
            .clickable(role = SemanticsRole.Button, onClick = onClick)
            .padding(20.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Box(Modifier.size(72.dp).clip(CircleShape).background(colors.fond), contentAlignment = Alignment.Center) { signe() }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(title, style = MaterialTheme.typography.titleLarge)
            Text(description, style = MaterialTheme.typography.bodyMedium.copy(fontSize = MaterialTheme.typography.labelLarge.fontSize), color = colors.encreDouce)
        }
    }
}
