package dev.klitsie.statemachine.diagnostics

sealed interface DiagnosticsState {
	sealed interface Inactive : DiagnosticsState {
		data object Idle : Inactive
		data object Standby : Inactive
	}

	sealed interface Active : DiagnosticsState {
		sealed interface Playing : Active {
			data object Standard : Playing
			data object FastForward : Playing
		}

		data object Paused : Active
		data object Buffering : Active
	}

	data object Error : DiagnosticsState
}

sealed interface DiagnosticsEvent {
	data object PowerOn : DiagnosticsEvent
	data object PowerOff : DiagnosticsEvent
	data object Play : DiagnosticsEvent
	data object Pause : DiagnosticsEvent
	data object Resume : DiagnosticsEvent
	data object Buffer : DiagnosticsEvent
	data object FastForward : DiagnosticsEvent
	data object NormalSpeed : DiagnosticsEvent
	data object TriggerError : DiagnosticsEvent
	data object Recover : DiagnosticsEvent
	data object Reset : DiagnosticsEvent
}

sealed interface DiagnosticsEffect
