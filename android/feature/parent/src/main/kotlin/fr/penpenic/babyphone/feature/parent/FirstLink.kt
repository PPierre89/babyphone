package fr.penpenic.babyphone.feature.parent

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.async
import kotlinx.coroutines.selects.select
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Deux chemins tentés ensemble, le premier qui aboutit l'emporte. [preferred] (le Wi-Fi) a [headStartMs] d'avance :
 * à la maison il gagne toujours ; ailleurs, on n'attend plus la fin de ses essais pour passer par le NAS.
 *
 * Le perdant est abandonné sans être attendu (une connexion TCP en cours ne s'interrompt pas) : c'est pourquoi les
 * essais vivent dans [scope]. S'il aboutit quand même, avant ou après, [discard] le referme.
 */
internal suspend fun <T : Any> firstLink(
    scope: CoroutineScope,
    headStartMs: Long,
    preferred: suspend () -> T?,
    fallback: suspend () -> T?,
    discard: (T) -> Unit,
): T? {
    val lock = Any()
    val arrived = mutableListOf<T>()
    var over = false
    fun attempt(block: suspend () -> T?): Deferred<T?> = scope.async {
        block()?.also { result ->
            val late = synchronized(lock) { over.also { if (!it) arrived += result } }
            if (late) discard(result)
        }
    }

    val attempts = mutableListOf<Deferred<T?>>()
    var chosen: T? = null
    try {
        val first = attempt(preferred).also { attempts += it }
        chosen = withTimeoutOrNull(headStartMs) { first.await() }
        if (chosen == null) {
            val second = attempt(fallback).also { attempts += it }
            val earliest = select {
                first.onAwait { it }
                second.onAwait { it }
            }
            chosen = earliest ?: first.await() ?: second.await()
        }
        return chosen
    } finally {
        attempts.forEach { it.cancel() }
        val kept = chosen
        val unused = synchronized(lock) {
            over = true
            arrived.filter { it !== kept }
        }
        unused.forEach(discard)
    }
}
