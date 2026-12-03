package dev.klitsie.statemachine.diagnostics

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dev.klitsie.statemachine.stateMachine
import kotlinx.coroutines.awaitCancellation
import kotlin.reflect.KClass

class DiagnosticsViewModel : ViewModel() {

	val stateMachine = stateMachine<DiagnosticsState, DiagnosticsEffect, DiagnosticsEvent>(
		scope = viewModelScope,
		initialState = DiagnosticsState.Inactive.Idle,
	) {
		onEvent<DiagnosticsEvent.Reset> { _, _ -> DiagnosticsState.Inactive.Idle }
		onEvent<DiagnosticsEvent.TriggerError> { _, _ -> DiagnosticsState.Error }

		nestedState<DiagnosticsState.Inactive> {
			state<DiagnosticsState.Inactive.Idle> {
				onEvent<DiagnosticsEvent.PowerOn> { _, _ -> DiagnosticsState.Active.Buffering }
				onEvent<DiagnosticsEvent.Play> { _, _ -> DiagnosticsState.Active.Playing.Standard }
				onEvent<DiagnosticsEvent.PowerOff> { _, _ -> DiagnosticsState.Inactive.Standby }
			}
			state<DiagnosticsState.Inactive.Standby> {
				onEvent<DiagnosticsEvent.PowerOn> { _, _ -> DiagnosticsState.Inactive.Idle }
			}
		}

		nestedState<DiagnosticsState.Active> {
			onEvent<DiagnosticsEvent.PowerOff> { _, _ -> DiagnosticsState.Inactive.Standby }

			state<DiagnosticsState.Active.Buffering> {
				sideEffect {
					awaitCancellation()
				}
				onEvent<DiagnosticsEvent.Play> { _, _ -> DiagnosticsState.Active.Playing.Standard }
			}

			state<DiagnosticsState.Active.Paused> {
				onEvent<DiagnosticsEvent.Resume> { _, _ -> DiagnosticsState.Active.Playing.Standard }
				onEvent<DiagnosticsEvent.Buffer> { _, _ -> DiagnosticsState.Active.Buffering }
			}

			nestedState<DiagnosticsState.Active.Playing> {
				onEvent<DiagnosticsEvent.Pause> { _, _ -> DiagnosticsState.Active.Paused }
				onEvent<DiagnosticsEvent.Buffer> { _, _ -> DiagnosticsState.Active.Buffering }

				state<DiagnosticsState.Active.Playing.Standard> {
					onEvent<DiagnosticsEvent.FastForward> { _, _ -> DiagnosticsState.Active.Playing.FastForward }
				}

				state<DiagnosticsState.Active.Playing.FastForward> {
					sideEffect {
						awaitCancellation()
					}
					onEvent<DiagnosticsEvent.NormalSpeed> { _, _ -> DiagnosticsState.Active.Playing.Standard }
				}
			}
		}

		state<DiagnosticsState.Error> {
			onEvent<DiagnosticsEvent.Recover> { _, _ -> DiagnosticsState.Inactive.Idle }
		}
	}

	fun sendEvent(eventClass: KClass<out DiagnosticsEvent>) {
		val event = when (eventClass) {
			DiagnosticsEvent.PowerOn::class -> DiagnosticsEvent.PowerOn
			DiagnosticsEvent.PowerOff::class -> DiagnosticsEvent.PowerOff
			DiagnosticsEvent.Play::class -> DiagnosticsEvent.Play
			DiagnosticsEvent.Pause::class -> DiagnosticsEvent.Pause
			DiagnosticsEvent.Resume::class -> DiagnosticsEvent.Resume
			DiagnosticsEvent.Buffer::class -> DiagnosticsEvent.Buffer
			DiagnosticsEvent.FastForward::class -> DiagnosticsEvent.FastForward
			DiagnosticsEvent.NormalSpeed::class -> DiagnosticsEvent.NormalSpeed
			DiagnosticsEvent.TriggerError::class -> DiagnosticsEvent.TriggerError
			DiagnosticsEvent.Recover::class -> DiagnosticsEvent.Recover
			DiagnosticsEvent.Reset::class -> DiagnosticsEvent.Reset
			else -> null
		}
		if (event != null) {
			stateMachine.send(event)
		}
	}
}
