package fr.penpenic.babyphone.core.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import fr.penpenic.babyphone.core.ui.theme.Babyphone

/**
 * Champ de nom : il s'enregistre au bouton ou à la touche « OK » du clavier, et le confirme.
 * Avant, le bouton n'apparaissait qu'une fois le texte modifié, discret : on quittait souvent sans enregistrer.
 */
@Composable
fun ChampNom(
    nom: String,
    libelle: String,
    enregistrer: String,
    enregistre: String,
    onEnregistrer: (String) -> Unit,
    modifier: Modifier = Modifier,
    aide: String? = null,
    longueurMax: Int = 40,
) {
    var texte by remember(nom) { mutableStateOf(nom) }
    var confirme by remember { mutableStateOf(false) }
    val focus = LocalFocusManager.current
    val change = texte.isNotBlank() && texte.trim() != nom
    val valider = {
        if (change) {
            onEnregistrer(texte.trim())
            confirme = true
        }
        focus.clearFocus()
    }
    Column(modifier, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedTextField(
            value = texte,
            onValueChange = {
                texte = it.take(longueurMax)
                confirme = false
            },
            label = { Text(libelle) },
            singleLine = true,
            shape = MaterialTheme.shapes.small,
            keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences, imeAction = ImeAction.Done),
            keyboardActions = KeyboardActions(onDone = { valider() }),
            modifier = Modifier.fillMaxWidth(),
        )
        when {
            change -> BoutonTonal(enregistrer, valider)
            confirme -> Aide(enregistre, couleur = Babyphone.colors.sauge)
            aide != null -> Aide(aide)
        }
    }
}
