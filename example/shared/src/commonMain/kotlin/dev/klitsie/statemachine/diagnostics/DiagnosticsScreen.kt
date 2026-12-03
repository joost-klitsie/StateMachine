package dev.klitsie.statemachine.diagnostics

import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun DiagnosticsScreen(
	onBack: () -> Unit,
) {
	val viewModel = viewModel { DiagnosticsViewModel() }
	val state by viewModel.stateMachine.collectAsStateWithLifecycle()
	val diagnostics = remember(state) { viewModel.stateMachine.inspect() }

	Scaffold(
		topBar = {
			TopAppBar(
				title = { Text("Diagnostics Example") },
				navigationIcon = {
					Button(onClick = onBack) {
						Text("Back")
					}
				},
			)
		},
	) { padding ->
		Column(
			modifier = Modifier
				.fillMaxSize()
				.padding(padding)
				.padding(16.dp)
				.verticalScroll(rememberScrollState()),
			horizontalAlignment = Alignment.CenterHorizontally,
			verticalArrangement = Arrangement.spacedBy(16.dp),
		) {
			// Current State Section
			Card(
				modifier = Modifier.fillMaxWidth(),
				colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer),
			) {
				Column(
					modifier = Modifier
						.padding(16.dp)
						.animateContentSize()
						.fillMaxWidth(),
					horizontalAlignment = Alignment.Start,
				) {
					Text(
						text = "Current State",
						style = MaterialTheme.typography.titleMedium,
						color = MaterialTheme.colorScheme.onPrimaryContainer,
					)
					Spacer(modifier = Modifier.height(4.dp))
					Text(
						text = state::class.simpleName ?: "Unknown",
						style = MaterialTheme.typography.headlineMedium,
						color = MaterialTheme.colorScheme.onPrimaryContainer,
					)
				}
			}

			// State Hierarchy Section
			Card(
				modifier = Modifier.fillMaxWidth(),
			) {
				Column(
					modifier = Modifier
						.padding(16.dp)
						.animateContentSize()
						.fillMaxWidth(),
					horizontalAlignment = Alignment.Start,
				) {
					Text(
						text = "State Hierarchy",
						style = MaterialTheme.typography.titleMedium,
					)
					Spacer(modifier = Modifier.height(8.dp))
					diagnostics.hierarchy.forEachIndexed { index, node ->
						val nodeName = node.stateClass?.simpleName ?: "Root"
						Row(
							verticalAlignment = Alignment.CenterVertically,
							modifier = Modifier.padding(vertical = 2.dp),
						) {
							val indent = buildString {
								repeat(index) { append("\t\t\t") }
							}
							Text(
								text = "$indent${index + 1}. $nodeName",
								style = if (index == diagnostics.hierarchy.lastIndex) {
									MaterialTheme.typography.bodyLarge
								} else {
									MaterialTheme.typography.bodyMedium
								},
							)
						}
					}
				}
			}

			// Accepted Events Section
			Card(
				modifier = Modifier.fillMaxWidth(),
			) {
				Column(
					modifier = Modifier
						.padding(16.dp)
						.animateContentSize()
						.fillMaxWidth(),
					horizontalAlignment = Alignment.Start,
				) {
					Text(
						text = "Accepted Events",
						style = MaterialTheme.typography.titleMedium,
					)
					Spacer(modifier = Modifier.height(8.dp))
					val acceptedEvents = remember(diagnostics) {
						diagnostics.hierarchy
							.flatMap { it.acceptedEvents }
							.distinct()
					}

					if (acceptedEvents.isEmpty()) {
						Text(
							text = "No accepted events",
							style = MaterialTheme.typography.bodyMedium,
							color = MaterialTheme.colorScheme.onSurfaceVariant,
						)
					} else {
						FlowRow(
							horizontalArrangement = Arrangement.spacedBy(8.dp),
							verticalArrangement = Arrangement.spacedBy(8.dp),
						) {
							acceptedEvents.forEach { eventClass ->
								val eventName = eventClass.simpleName ?: "Unknown"
								Button(
									onClick = { viewModel.sendEvent(eventClass) },
								) {
									Text(eventName)
								}
							}
						}
					}
				}
			}
		}
	}
}
