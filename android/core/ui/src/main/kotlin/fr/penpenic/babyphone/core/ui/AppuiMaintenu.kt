package fr.penpenic.babyphone.core.ui

import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput

/**
 * Appui maintenu (« Maintenir pour parler ») : [onAppui] quand le doigt se pose, [onRelache] quand il se lève.
 * Entre les deux, le doigt peut glisser, même hors du bouton : à moitié endormi, personne ne garde le pouce immobile.
 * Le geste garde tous ses mouvements pour lui, sinon la page se mettrait à défiler et couperait la parole.
 */
@Composable
fun Modifier.appuiMaintenu(onAppui: () -> Unit, onRelache: () -> Unit): Modifier {
    val appui by rememberUpdatedState(onAppui)
    val relache by rememberUpdatedState(onRelache)
    return pointerInput(Unit) {
        awaitEachGesture {
            val doigt = awaitFirstDown()
            doigt.consume()
            appui()
            try {
                do {
                    val changes = awaitPointerEvent().changes
                    changes.forEach { it.consume() }
                } while (changes.any { it.id == doigt.id && it.pressed })
            } finally {
                // Y compris si le système reprend l'écran ou si le bouton disparaît : le micro ne reste jamais ouvert.
                relache()
            }
        }
    }
}
