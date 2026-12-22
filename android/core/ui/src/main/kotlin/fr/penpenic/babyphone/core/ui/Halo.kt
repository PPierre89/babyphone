package fr.penpenic.babyphone.core.ui

import android.provider.Settings
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import fr.penpenic.babyphone.core.ui.theme.Babyphone
import fr.penpenic.babyphone.core.ui.theme.BabyphoneColors
import fr.penpenic.babyphone.core.ui.theme.BabyphoneTextStyles
import kotlin.math.roundToInt

/** État de la chambre, tel que le halo l'affiche. */
enum class HaloEtat {
    CALME,
    BRUIT,
    PLEURS,
    INJOIGNABLE,
    CONNEXION,

    /** La détection est en pause : on ne sait pas si la chambre est calme. */
    PAUSE,
}

/** Couleur d'un état : sauge (calme), ambre (bruit), corail (pleurs, injoignable), encre-douce (connexion, pause). */
fun HaloEtat.couleur(colors: BabyphoneColors): Color = when (this) {
    HaloEtat.CALME -> colors.sauge
    HaloEtat.BRUIT -> colors.ambre
    HaloEtat.PLEURS, HaloEtat.INJOIGNABLE -> colors.corail
    HaloEtat.CONNEXION, HaloEtat.PAUSE -> colors.encreDouce
}

/**
 * Le halo : l'état de la chambre lisible d'un coup d'œil, élément signature de Babyphone (un par écran).
 * Un disque cerclé de la couleur de l'état, une lueur qui respire (lentement au calme, vite pendant les pleurs),
 * un mot au centre. La couleur n'est jamais seule : le mot change avec elle, et l'anneau devient pointillé
 * quand la liaison est perdue. L'animation s'arrête si le système a coupé les animations.
 *
 * Le mot tient toujours sur une ligne, sans être coupé : sa taille s'ajuste à la largeur du disque.
 *
 * @param dessus petite ligne au-dessus du mot (« À l'écoute »).
 * @param dessous durée ou précision sous le mot (« depuis 2 h 14 »).
 * @param attenue version mode nuit : couleurs à 40 %, sans fond. Pleurs et injoignable gardent leur pleine
 *   intensité : ce sont les deux états qu'il faut voir de loin, les yeux à demi fermés.
 */
@Composable
fun Halo(
    etat: HaloEtat,
    mot: String,
    modifier: Modifier = Modifier,
    dessus: String? = null,
    dessous: String? = null,
    diametre: Dp = 248.dp,
    attenue: Boolean = false,
) {
    val colors = Babyphone.colors
    val couleur by animateColorAsState(etat.couleur(colors), label = "halo")
    val animations = rememberAnimationsOn()
    val anneauPlein = etat == HaloEtat.PLEURS || etat == HaloEtat.INJOIGNABLE
    val souffle = if (animations) {
        rememberSouffle(
            when (etat) {
                HaloEtat.CALME -> 5_000
                HaloEtat.PLEURS, HaloEtat.INJOIGNABLE -> 1_400
                else -> 3_000
            },
        )
    } else {
        remember { mutableFloatStateOf(1f) }
    }
    val intensite = if (attenue && !anneauPlein) 0.4f else 1f
    val fond = if (attenue) Color.Black else colors.fond
    val lueur = if (diametre < 248.dp) 14.dp else 28.dp

    // Grandes polices : le texte rétrécit au-delà de 130 % pour rester dans le disque, de taille fixe.
    val reduction = LocalDensity.current.fontScale.let { if (it > 1.3f) 1.3f / it else 1f }
    Box(modifier.size(diametre + lueur * 2), contentAlignment = Alignment.Center) {
        Canvas(Modifier.matchParentSize()) {
            val c = Offset(size.width / 2, size.height / 2)
            val disque = diametre.toPx() / 2 - 18.dp.toPx()
            val rayonLueur = (diametre.toPx() / 2 + lueur.toPx()) * (0.96f + 0.06f * souffle.value)
            // Lu ici, au moment de dessiner : la respiration ne refait ni la mise en page ni les textes.
            val alpha = (0.55f + 0.45f * souffle.value) * intensite
            drawCircle(
                brush = Brush.radialGradient(
                    0f to couleur.copy(alpha = 0.34f * alpha),
                    0.62f to couleur.copy(alpha = 0.10f * alpha),
                    1f to Color.Transparent,
                    center = c,
                    radius = rayonLueur,
                ),
                radius = rayonLueur,
                center = c,
            )
            drawCircle(fond, radius = disque, center = c)
            drawCircle(
                couleur.copy(alpha = (if (anneauPlein) 1f else 0.55f) * intensite),
                radius = disque,
                center = c,
                style = Stroke(width = (if (anneauPlein) 2.dp else 1.5.dp).toPx()),
            )
            if (etat == HaloEtat.INJOIGNABLE) {
                val tiret = 6.dp.toPx()
                drawCircle(
                    couleur.copy(alpha = 0.6f * intensite),
                    radius = disque + 10.dp.toPx(),
                    center = c,
                    style = Stroke(width = 2.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(tiret, tiret))),
                )
            }
        }
        Column(
            Modifier.width(diametre - 64.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            val douce = colors.encreDouce.copy(alpha = intensite)
            // Seul l'état est annoncé par TalkBack quand il change ; la durée se lit sans être annoncée chaque seconde.
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                modifier = Modifier.clearAndSetSemantics {
                    contentDescription = listOfNotNull(dessus, mot).joinToString(", ")
                    liveRegion = LiveRegionMode.Polite
                },
            ) {
                dessus?.let { Text(it, style = MaterialTheme.typography.titleSmall.reduite(reduction), color = douce, textAlign = TextAlign.Center) }
                Text(
                    mot,
                    style = BabyphoneTextStyles.halo.copy(lineHeight = 1.08.em),
                    color = couleur.copy(alpha = intensite),
                    textAlign = TextAlign.Center,
                    maxLines = 1,
                    softWrap = false,
                    autoSize = TextAutoSize.StepBased(minFontSize = 12.sp, maxFontSize = BabyphoneTextStyles.halo.fontSize * (diametre.value / 248f * reduction), stepSize = 0.5.sp),
                )
            }
            dessous?.let {
                Text(it, style = BabyphoneTextStyles.chiffres.copy(fontSize = 15.sp * reduction, lineHeight = 20.sp * reduction), color = colors.encre.copy(alpha = intensite), textAlign = TextAlign.Center, modifier = Modifier.widthIn(max = diametre - 80.dp))
            }
        }
    }
}

/**
 * La respiration, de 0 à 1 et retour en [periode] ms, par paliers trop fins pour se voir : l'écran n'est redessiné
 * qu'à chaque palier (une dizaine de fois par seconde au calme) et non à chaque image, toute la nuit en mode nuit.
 */
@Composable
private fun rememberSouffle(periode: Int): State<Float> {
    val transition = rememberInfiniteTransition(label = "souffle")
    val continu = transition.animateFloat(0f, 1f, infiniteRepeatable(tween(periode / 2, easing = FastOutSlowInEasing), RepeatMode.Reverse), label = "souffle")
    return remember(continu) { derivedStateOf { (continu.value * PALIERS).roundToInt() / PALIERS } }
}

private const val PALIERS = 32f

private fun TextStyle.reduite(facteur: Float): TextStyle = if (facteur >= 1f) this else copy(fontSize = fontSize * facteur, lineHeight = lineHeight * facteur)

/** Faux si l'utilisateur a coupé les animations du système (Accessibilité › Supprimer les animations). */
@Composable
fun rememberAnimationsOn(): Boolean {
    val context = LocalContext.current
    return remember(context) {
        runCatching { Settings.Global.getFloat(context.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) }.getOrDefault(1f) > 0f
    }
}
