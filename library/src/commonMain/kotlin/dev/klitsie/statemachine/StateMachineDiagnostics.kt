package dev.klitsie.statemachine

import kotlin.reflect.KClass

/**
 * Diagnostic information for a [StateMachine].
 *
 * @param S The base type for all states.
 * @param E The type for events.
 * @property isActive Whether the state machine is currently active and collecting.
 * @property currentState The current state of the state machine.
 * @property hierarchy The list of active nodes in the hierarchy, from root down to the current state.
 */
data class StateMachineDiagnostics<out S : Any, out E : Any>(
	val isActive: Boolean,
	val currentState: S,
	val hierarchy: List<ActiveNodeDiagnostics<S, E>>,
)

/**
 * Diagnostic information for a single node in the active state hierarchy.
 *
 * @param S The base type for all states.
 * @param E The type for events.
 * @property stateClass The [KClass] of the state definition, or `null` for the root/machine level.
 * @property acceptedEvents The set of event types accepted by this node.
 * @property runningSideEffects The list of currently executing side effects for this node.
 */
data class ActiveNodeDiagnostics<out S : Any, out E : Any>(
	val stateClass: KClass<out S>?,
	val acceptedEvents: Set<KClass<out E>>,
	val runningSideEffects: List<RunningSideEffectDiagnostics>,
)

/**
 * Diagnostic information for a running side effect.
 *
 * @property key The key that the side effect was launched with.
 */
data class RunningSideEffectDiagnostics(
	val key: Any?,
)
