package fr.penpenic.babyphone.core.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import fr.penpenic.babyphone.core.ui.theme.Babyphone
import fr.penpenic.babyphone.core.ui.theme.BabyphoneTextStyles

/* Composants de la charte Babyphone. Les écrans n'emploient aucune couleur en dur : ils passent par ici. */

/** En-tête d'écran : surtitre discret, titre en Fraunces, actions-icônes à droite. */
@Composable
fun EnTete(titre: String, modifier: Modifier = Modifier, surtitre: String? = null, actions: @Composable RowScope.() -> Unit = {}) {
    Row(
        modifier.fillMaxWidth().padding(start = 20.dp, end = 8.dp, top = 16.dp, bottom = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            surtitre?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = Babyphone.colors.encreDouce) }
            Text(titre, style = MaterialTheme.typography.headlineLarge, maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
        actions()
    }
}

/** En-tête d'une page secondaire (Réglages) : le retour à gauche, puis le titre. */
@Composable
fun EnTetePage(titre: String, retour: String, onRetour: () -> Unit, modifier: Modifier = Modifier, surtitre: String? = null) {
    Row(
        modifier.fillMaxWidth().padding(start = 4.dp, end = 20.dp, top = 12.dp, bottom = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        BoutonIcone(BabyphoneIcons.Retour, retour, onRetour, teinte = Babyphone.colors.encre)
        Column(Modifier.weight(1f).padding(start = 4.dp)) {
            surtitre?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = Babyphone.colors.encreDouce) }
            Text(titre, style = MaterialTheme.typography.headlineLarge, maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
    }
}

/** Bouton-icône de 48 dp, encre-douce par défaut. */
@Composable
fun BoutonIcone(icone: ImageVector, description: String, onClick: () -> Unit, modifier: Modifier = Modifier, teinte: Color = Babyphone.colors.encreDouce) {
    IconButton(onClick = onClick, modifier = modifier.size(48.dp)) { Icon(icone, contentDescription = description, tint = teinte) }
}

/** Groupe de commandes d'un même sujet : surface, rayon 24, pas d'ombre ni de contour. */
@Composable
fun Carte(
    modifier: Modifier = Modifier,
    titre: String? = null,
    icone: ImageVector? = null,
    fin: @Composable RowScope.() -> Unit = {},
    contenu: @Composable ColumnScope.() -> Unit,
) {
    Column(
        modifier.fillMaxWidth().clip(MaterialTheme.shapes.medium).background(Babyphone.colors.surface).padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        if (titre != null) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                icone?.let { Icon(it, contentDescription = null, tint = Babyphone.colors.encreDouce) }
                Text(titre, style = MaterialTheme.typography.titleLarge, modifier = Modifier.weight(1f))
                fin()
            }
        }
        contenu()
    }
}

/** Filet entre deux lignes d'une carte. */
@Composable
fun Separateur(modifier: Modifier = Modifier) = HorizontalDivider(modifier, thickness = 1.dp, color = Babyphone.colors.trait)

/** Texte d'aide : 13 sp, encre-douce. */
@Composable
fun Aide(texte: String, modifier: Modifier = Modifier, couleur: Color = Babyphone.colors.encreDouce, textAlign: TextAlign? = null) {
    Text(texte, modifier = modifier, style = MaterialTheme.typography.bodySmall, color = couleur, textAlign = textAlign)
}

private val HauteurBouton = 56.dp

@Composable
private fun BoutonPlein(texte: String, onClick: () -> Unit, fond: Color, encre: Color, modifier: Modifier, icone: ImageVector?, enabled: Boolean) {
    Button(
        onClick = onClick,
        modifier = modifier.heightIn(min = HauteurBouton),
        enabled = enabled,
        shape = CircleShape,
        colors = ButtonDefaults.buttonColors(
            containerColor = fond,
            contentColor = encre,
            disabledContainerColor = Babyphone.colors.surfaceHaute,
            disabledContentColor = Babyphone.colors.encreDouce,
        ),
        contentPadding = PaddingValues(horizontal = 24.dp),
    ) {
        icone?.let {
            Icon(it, contentDescription = null, modifier = Modifier.size(22.dp))
            Spacer(Modifier.width(10.dp))
        }
        Text(texte, style = MaterialTheme.typography.labelLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

/** L'action principale de l'écran, une seule : plein ambre. */
@Composable
fun BoutonPrincipal(texte: String, onClick: () -> Unit, modifier: Modifier = Modifier, icone: ImageVector? = null, enabled: Boolean = true) =
    BoutonPlein(texte, onClick, Babyphone.colors.ambre, Babyphone.colors.surAmbre, modifier, icone, enabled)

/** Action secondaire de même niveau : surface-haute. */
@Composable
fun BoutonTonal(texte: String, onClick: () -> Unit, modifier: Modifier = Modifier, icone: ImageVector? = null, enabled: Boolean = true) =
    BoutonPlein(texte, onClick, Babyphone.colors.surfaceHaute, Babyphone.colors.encre, modifier, icone, enabled)

/** Arrêter, oublier : corail-voile. Toujours confirmé quand c'est irréversible. */
@Composable
fun BoutonDanger(texte: String, onClick: () -> Unit, modifier: Modifier = Modifier, icone: ImageVector? = null, enabled: Boolean = true) =
    BoutonPlein(texte, onClick, Babyphone.colors.corailVoile, Babyphone.colors.encre, modifier, icone, enabled)

/** Action rare : texte ambre. */
@Composable
fun BoutonDiscret(texte: String, onClick: () -> Unit, modifier: Modifier = Modifier, icone: ImageVector? = null, couleur: Color = Babyphone.colors.ambre) {
    TextButton(onClick = onClick, modifier = modifier.heightIn(min = 48.dp), shape = CircleShape) {
        icone?.let {
            Icon(it, contentDescription = null, tint = couleur, modifier = Modifier.size(20.dp))
            Spacer(Modifier.width(8.dp))
        }
        Text(texte, style = MaterialTheme.typography.labelLarge, color = couleur)
    }
}

enum class Ton { ALERTE, INFO }

/** Ce qui empêche Babyphone de bien veiller, et comment le régler : une phrase, un bouton. */
@Composable
fun Bandeau(
    titre: String,
    modifier: Modifier = Modifier,
    texte: String? = null,
    icone: ImageVector = BabyphoneIcons.Alerte,
    ton: Ton = Ton.ALERTE,
    action: String? = null,
    onAction: () -> Unit = {},
) {
    val colors = Babyphone.colors
    val (fond, accent) = when (ton) {
        Ton.ALERTE -> colors.corailVoile to colors.corail
        Ton.INFO -> colors.ambreVoile to colors.ambre
    }
    Row(
        modifier.fillMaxWidth().clip(MaterialTheme.shapes.medium).background(fond).padding(16.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Icon(icone, contentDescription = null, tint = accent, modifier = Modifier.padding(top = 2.dp))
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(titre, style = MaterialTheme.typography.titleSmall, color = colors.encre)
            texte?.let { Text(it, style = MaterialTheme.typography.bodyMedium.copy(fontSize = 15.sp, lineHeight = 22.sp), color = colors.encre) }
            if (action != null) {
                Button(
                    onClick = onAction,
                    modifier = Modifier.padding(top = 8.dp).heightIn(min = 44.dp),
                    shape = CircleShape,
                    colors = when (ton) {
                        Ton.ALERTE -> ButtonDefaults.buttonColors(containerColor = colors.corail, contentColor = colors.surCorail)
                        Ton.INFO -> ButtonDefaults.buttonColors(containerColor = colors.ambre, contentColor = colors.surAmbre)
                    },
                    contentPadding = PaddingValues(horizontal = 20.dp),
                ) { Text(action, style = MaterialTheme.typography.labelLarge) }
            }
        }
    }
}

/** Le chiffrement, dit simplement : pastille sauge avec cadenas (ou NAS). */
@Composable
fun Sceau(texte: String, modifier: Modifier = Modifier, icone: ImageVector = BabyphoneIcons.Cadenas) {
    val colors = Babyphone.colors
    Row(
        modifier.clip(CircleShape).background(colors.saugeVoile).padding(start = 10.dp, end = 14.dp, top = 6.dp, bottom = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Icon(icone, contentDescription = null, tint = colors.sauge, modifier = Modifier.size(18.dp))
        Text(texte, style = MaterialTheme.typography.labelMedium, color = colors.sauge)
    }
}

/** « 4F:2A:91:C0:… » → « 4F2A · 91C0 · … » : quatre groupes à comparer d'un téléphone à l'autre. */
fun formatEmpreinte(empreinte: String): String = empreinte.replace(":", "").chunked(4).joinToString(" · ")

/** Empreinte d'un appareil appairé, en chiffres tabulaires. */
@Composable
fun Empreinte(empreinte: String, modifier: Modifier = Modifier) {
    Text(
        formatEmpreinte(empreinte),
        modifier = modifier,
        style = BabyphoneTextStyles.chiffres.copy(fontSize = MaterialTheme.typography.bodySmall.fontSize, lineHeight = MaterialTheme.typography.bodySmall.lineHeight, fontWeight = MaterialTheme.typography.bodySmall.fontWeight),
        color = Babyphone.colors.encreDouce,
    )
}

/**
 * Commande ronde de la chambre (veilleuse, berceuse, vidéo…) : disque de 64, libellé dessous.
 * @param bascule le même libellé vaut allumé comme éteint. `false` : le libellé dit ce que fait l'appui (« Arrêter… »).
 */
@Composable
fun ActionRonde(
    label: String,
    icone: ImageVector,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    actif: Boolean = false,
    enabled: Boolean = true,
    bascule: Boolean = true,
) {
    val colors = Babyphone.colors
    Column(
        modifier
            .clip(MaterialTheme.shapes.small)
            .then(
                if (bascule) {
                    Modifier.toggleable(value = actif, enabled = enabled, role = Role.Switch, onValueChange = { onClick() })
                } else {
                    Modifier.clickable(enabled = enabled, role = Role.Button, onClick = onClick)
                },
            )
            .padding(4.dp)
            .width(72.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Box(
            Modifier
                .size(64.dp)
                .clip(CircleShape)
                .background(if (actif) colors.ambreVoile else colors.surfaceHaute)
                .then(if (actif) Modifier.border(1.5.dp, colors.ambre, CircleShape) else Modifier),
            contentAlignment = Alignment.Center,
        ) {
            Icon(icone, contentDescription = null, tint = if (!enabled) colors.encreDouce else if (actif) colors.ambre else colors.encre)
        }
        Text(
            label,
            style = MaterialTheme.typography.bodySmall,
            color = if (actif) colors.encre else colors.encreDouce,
            textAlign = TextAlign.Center,
            maxLines = 2,
        )
    }
}

/**
 * « Maintenir pour parler » : disque lavande de 96. Pendant l'appui, il se remplit et rayonne.
 * Le geste (appui maintenu, permission du micro) est fourni par l'appelant dans [rondModifier].
 */
@Composable
fun ParlerRond(parle: Boolean, label: String, modifier: Modifier = Modifier, rondModifier: Modifier = Modifier) {
    val colors = Babyphone.colors
    Column(modifier, horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(20.dp)) {
        Box(
            Modifier
                .size(96.dp)
                .drawBehind {
                    if (parle) {
                        val r = size.minDimension / 2
                        drawCircle(colors.lavande.copy(alpha = 0.45f), radius = r + 8.dp.toPx(), style = Stroke(2.dp.toPx()))
                        drawCircle(colors.lavande.copy(alpha = 0.2f), radius = r + 17.dp.toPx(), style = Stroke(2.dp.toPx()))
                    }
                }
                .clip(CircleShape)
                .background(if (parle) colors.lavande else colors.lavandeVoile)
                .then(rondModifier),
            contentAlignment = Alignment.Center,
        ) {
            Icon(BabyphoneIcons.Micro, contentDescription = null, tint = if (parle) colors.fond else colors.lavande, modifier = Modifier.size(32.dp))
        }
        Text(label, style = MaterialTheme.typography.titleSmall, color = if (parle) colors.lavande else colors.encre, textAlign = TextAlign.Center)
    }
}

/** Une puce : choisie = ambre-voile, texte et contour ambre. */
@Composable
fun Puce(label: String, choisie: Boolean, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val colors = Babyphone.colors
    Box(
        modifier
            .minimumInteractiveComponentSize()
            .heightIn(min = 40.dp)
            .clip(CircleShape)
            .background(if (choisie) colors.ambreVoile else colors.surfaceHaute)
            .then(if (choisie) Modifier.border(1.5.dp, colors.ambre, CircleShape) else Modifier)
            .selectable(selected = choisie, role = Role.RadioButton, onClick = onClick)
            .padding(horizontal = 16.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(label, style = MaterialTheme.typography.labelLarge, color = if (choisie) colors.ambre else colors.encre, maxLines = 1)
    }
}

/** Un choix parmi quelques valeurs (cinq au plus). */
@Composable
fun <T> Puces(options: List<Pair<T, String>>, choisie: T?, onChoix: (T) -> Unit, modifier: Modifier = Modifier) {
    FlowRow(modifier, horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(0.dp)) {
        options.forEach { (valeur, label) -> Puce(label, valeur == choisie, onClick = { onChoix(valeur) }) }
    }
}

/** Ligne de réglage : libellé, aide facultative, interrupteur ; toute la ligne est touchable. */
@Composable
fun Reglage(libelle: String, coche: Boolean, onChange: (Boolean) -> Unit, modifier: Modifier = Modifier, aide: String? = null, enabled: Boolean = true) {
    val colors = Babyphone.colors
    Row(
        modifier.fillMaxWidth().toggleable(value = coche, enabled = enabled, role = Role.Switch, onValueChange = onChange).padding(vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(libelle, style = MaterialTheme.typography.titleSmall.copy(fontSize = MaterialTheme.typography.bodyMedium.fontSize, lineHeight = MaterialTheme.typography.bodyMedium.lineHeight))
            aide?.let { Aide(it) }
        }
        Switch(
            checked = coche,
            onCheckedChange = null,
            enabled = enabled,
            colors = SwitchDefaults.colors(
                checkedThumbColor = colors.surAmbre,
                checkedTrackColor = colors.ambre,
                checkedBorderColor = colors.ambre,
                uncheckedThumbColor = colors.encreDouce,
                uncheckedTrackColor = colors.surfaceHaute,
                uncheckedBorderColor = colors.encreDouce,
            ),
        )
    }
}

/**
 * Confirmation d'une action qu'on ne défait pas d'un geste (arrêter la surveillance, oublier un appareil).
 * Le bouton de confirmation nomme l'action ; « Annuler » est à gauche.
 */
@Composable
fun Confirmation(titre: String, texte: String, action: String, onConfirmer: () -> Unit, onAnnuler: () -> Unit, annuler: String = "Annuler") {
    AlertDialog(
        onDismissRequest = onAnnuler,
        title = { Text(titre, style = MaterialTheme.typography.titleLarge) },
        text = { Text(texte, style = MaterialTheme.typography.bodyMedium) },
        confirmButton = {
            TextButton(onClick = onConfirmer) { Text(action, style = MaterialTheme.typography.labelLarge, color = Babyphone.colors.corail) }
        },
        dismissButton = { TextButton(onClick = onAnnuler) { Text(annuler, style = MaterialTheme.typography.labelLarge) } },
    )
}

/** Ligne « libellé … valeur », valeur en chiffres tabulaires. */
@Composable
fun LigneInfo(libelle: String, valeur: String, modifier: Modifier = Modifier) {
    Row(modifier.fillMaxWidth().padding(vertical = 2.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(libelle, style = MaterialTheme.typography.bodyMedium, color = Babyphone.colors.encreDouce, modifier = Modifier.weight(1f))
        Text(valeur, style = BabyphoneTextStyles.chiffres, color = Babyphone.colors.encre, textAlign = TextAlign.End)
    }
}

/** Le signe dans sa lueur ambre : l'état « tout tourne » du téléphone bébé. */
@Composable
fun SigneLumineux(modifier: Modifier = Modifier, taille: Dp = 112.dp, intensite: Float = 1f) {
    val ambre = Babyphone.colors.ambre
    Box(
        modifier.size(taille).drawBehind {
            drawCircle(
                brush = Brush.radialGradient(
                    0f to ambre.copy(alpha = 0.30f * intensite),
                    0.7f to ambre.copy(alpha = 0.06f * intensite),
                    1f to Color.Transparent,
                ),
            )
        },
        contentAlignment = Alignment.Center,
    ) {
        BabyphoneMark(size = taille / 2)
    }
}
