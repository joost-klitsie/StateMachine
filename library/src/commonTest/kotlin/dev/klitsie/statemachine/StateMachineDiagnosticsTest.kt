package dev.klitsie.statemachine

import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runTest
import kotlin.test.*
import kotlin.time.Duration.Companion.milliseconds

/**
 * Test suite for verifying the [StateMachine.inspect] diagnostic API.
 *
 * Covers:
 * - Active state lifecycle (`isActive`, cancellation cleanup)
 * - Hierarchy tree traversal across nested state machines (root -> parent -> child)
 * - Event isolation (events from inactive states/branches are not present in the active hierarchy)
 * - Deeply nested state machines (3+ levels)
 * - Side effect diagnostics with custom keys, state transitions, and completed jobs
 * - Edge cases (undefined states, empty machines, multiple handlers/effects per node)
 */
@OptIn(ExperimentalCoroutinesApi::class)
class StateMachineDiagnosticsTest {

	private sealed interface TreeState {
		sealed interface BranchA : TreeState {
			data class LeafA1(val value: String = "A1") : BranchA
			data class LeafA2(val value: String = "A2") : BranchA
		}

		sealed interface BranchB : TreeState {
			data class LeafB1(val value: String = "B1") : BranchB
			data class LeafB2(val value: String = "B2") : BranchB
		}

		data class Undefined(val value: String = "undef") : TreeState
	}

	private sealed interface DeepState {
		sealed interface Level1 : DeepState {
			sealed interface Level2 : Level1 {
				data class Level3(val value: String = "deep") : Level2
			}
		}
	}

	private sealed interface TreeEvent {
		data object RootAction : TreeEvent
		data object BranchAAction : TreeEvent
		data object BranchBAction : TreeEvent
		data object ToLeafA1 : TreeEvent
		data object ToLeafA2 : TreeEvent
		data object ToLeafB1 : TreeEvent
		data object ToLeafB2 : TreeEvent
		data object ToUndefined : TreeEvent
	}

	private sealed interface TreeEffect {
		data object Log : TreeEffect
	}

	@Test
	fun `Check active state lifecycle in diagnostics`() = runTest {
		val machine = stateMachine<TestState, TestEffect, TestEvent>(
			scope = backgroundScope,
			initialState = TestState.StateA("init"),
			started = SharingStarted.WhileSubscribed(),
		) {
			state<TestState.StateA> {
				sideEffect(key = { "stateA-key" }) {
					awaitCancellation()
				}
			}
		}

		// Before collection: inactive, no running side effects
		val initialDiagnostics = machine.inspect()
		assertFalse(initialDiagnostics.isActive)
		assertEquals(TestState.StateA("init"), initialDiagnostics.currentState)
		assertEquals(2, initialDiagnostics.hierarchy.size)
		assertTrue(initialDiagnostics.hierarchy.all { it.runningSideEffects.isEmpty() })

		// Start collection: active, side effect running
		val job = backgroundScope.launch { machine.collect() }
		advanceTimeBy(1.milliseconds)

		val activeDiagnostics = machine.inspect()
		assertTrue(activeDiagnostics.isActive)
		val stateANode = activeDiagnostics.hierarchy.first { it.stateClass == TestState.StateA::class }
		assertEquals(
			listOf(RunningSideEffectDiagnostics(key = "stateA-key")),
			stateANode.runningSideEffects,
		)

		// Cancel collection: inactive, running side effects wiped clean
		job.cancel()
		advanceTimeBy(1.milliseconds)

		val stoppedDiagnostics = machine.inspect()
		assertFalse(stoppedDiagnostics.isActive)
		assertTrue(stoppedDiagnostics.hierarchy.all { it.runningSideEffects.isEmpty() })
	}

	@Test
	fun `Check hierarchy traversal across nested state tree`() = runTest {
		val machine = stateMachine<TreeState, TreeEffect, TreeEvent>(
			scope = backgroundScope,
			initialState = TreeState.BranchA.LeafA1(),
			started = SharingStarted.Eagerly,
		) {
			nestedState<TreeState.BranchA> {
				state<TreeState.BranchA.LeafA1> {
					onEvent<TreeEvent.ToLeafA2> { _, _ -> TreeState.BranchA.LeafA2() }
					onEvent<TreeEvent.ToLeafB1> { _, _ -> TreeState.BranchB.LeafB1() }
				}
				state<TreeState.BranchA.LeafA2> {
					onEvent<TreeEvent.ToLeafB1> { _, _ -> TreeState.BranchB.LeafB1() }
				}
			}
			nestedState<TreeState.BranchB> {
				state<TreeState.BranchB.LeafB1> {
					onEvent<TreeEvent.ToLeafB2> { _, _ -> TreeState.BranchB.LeafB2() }
				}
				state<TreeState.BranchB.LeafB2>()
			}
		}

		backgroundScope.launch { machine.collect() }
		advanceTimeBy(1.milliseconds)

		// 1. Initial State: LeafA1 -> Hierarchy: [Root, BranchA, LeafA1]
		val diag1 = machine.inspect()
		assertEquals(TreeState.BranchA.LeafA1(), diag1.currentState)
		assertEquals(3, diag1.hierarchy.size)
		assertNull(diag1.hierarchy[0].stateClass)
		assertEquals(TreeState.BranchA::class, diag1.hierarchy[1].stateClass)
		assertEquals(TreeState.BranchA.LeafA1::class, diag1.hierarchy[2].stateClass)

		// 2. Transition within same branch: LeafA1 -> LeafA2 -> Hierarchy: [Root, BranchA, LeafA2]
		machine.send(TreeEvent.ToLeafA2)
		advanceTimeBy(1.milliseconds)

		val diag2 = machine.inspect()
		assertEquals(TreeState.BranchA.LeafA2(), diag2.currentState)
		assertEquals(3, diag2.hierarchy.size)
		assertNull(diag2.hierarchy[0].stateClass)
		assertEquals(TreeState.BranchA::class, diag2.hierarchy[1].stateClass)
		assertEquals(TreeState.BranchA.LeafA2::class, diag2.hierarchy[2].stateClass)

		// 3. Transition to different branch: LeafA2 -> LeafB1 -> Hierarchy: [Root, BranchB, LeafB1]
		machine.send(TreeEvent.ToLeafB1)
		advanceTimeBy(1.milliseconds)

		val diag3 = machine.inspect()
		assertEquals(TreeState.BranchB.LeafB1(), diag3.currentState)
		assertEquals(3, diag3.hierarchy.size)
		assertNull(diag3.hierarchy[0].stateClass)
		assertEquals(TreeState.BranchB::class, diag3.hierarchy[1].stateClass)
		assertEquals(TreeState.BranchB.LeafB1::class, diag3.hierarchy[2].stateClass)

		// 4. Transition within new branch: LeafB1 -> LeafB2 -> Hierarchy: [Root, BranchB, LeafB2]
		machine.send(TreeEvent.ToLeafB2)
		advanceTimeBy(1.milliseconds)

		val diag4 = machine.inspect()
		assertEquals(TreeState.BranchB.LeafB2(), diag4.currentState)
		assertEquals(3, diag4.hierarchy.size)
		assertNull(diag4.hierarchy[0].stateClass)
		assertEquals(TreeState.BranchB::class, diag4.hierarchy[1].stateClass)
		assertEquals(TreeState.BranchB.LeafB2::class, diag4.hierarchy[2].stateClass)
	}

	@Test
	fun `Check event isolation - events from other states and branches are not present in active hierarchy`() =
		runTest {
			val machine = stateMachine<TreeState, TreeEffect, TreeEvent>(
				scope = backgroundScope,
				initialState = TreeState.BranchA.LeafA1(),
				started = SharingStarted.Eagerly,
			) {
				onEvent<TreeEvent.RootAction> { state, _ -> state }

				nestedState<TreeState.BranchA> {
					onEvent<TreeEvent.BranchAAction> { state, _ -> state }

					state<TreeState.BranchA.LeafA1> {
						onEvent<TreeEvent.ToLeafA2> { _, _ -> TreeState.BranchA.LeafA2() }
						onEvent<TreeEvent.ToLeafB1> { _, _ -> TreeState.BranchB.LeafB1() }
					}
					state<TreeState.BranchA.LeafA2> {
						onEvent<TreeEvent.ToLeafB1> { _, _ -> TreeState.BranchB.LeafB1() }
					}
				}
				nestedState<TreeState.BranchB> {
					onEvent<TreeEvent.BranchBAction> { state, _ -> state }

					state<TreeState.BranchB.LeafB1> {
						onEvent<TreeEvent.ToLeafB2> { _, _ -> TreeState.BranchB.LeafB2() }
					}
					state<TreeState.BranchB.LeafB2>()
				}
			}

			backgroundScope.launch { machine.collect() }
			advanceTimeBy(1.milliseconds)

			// When in LeafA1:
			val diagA1 = machine.inspect()
			val rootNodeA1 = diagA1.hierarchy[0]
			val branchANodeA1 = diagA1.hierarchy[1]
			val leafA1Node = diagA1.hierarchy[2]

			assertEquals(setOf(TreeEvent.RootAction::class), rootNodeA1.acceptedEvents)
			assertEquals(setOf(TreeEvent.BranchAAction::class), branchANodeA1.acceptedEvents)
			assertEquals(setOf(TreeEvent.ToLeafA2::class, TreeEvent.ToLeafB1::class), leafA1Node.acceptedEvents)

			// All active events combined
			val allActiveEventsA1 = diagA1.hierarchy.flatMap { it.acceptedEvents }.toSet()
			assertTrue(TreeEvent.RootAction::class in allActiveEventsA1)
			assertTrue(TreeEvent.BranchAAction::class in allActiveEventsA1)
			assertTrue(TreeEvent.ToLeafA2::class in allActiveEventsA1)
			assertTrue(TreeEvent.ToLeafB1::class in allActiveEventsA1)

			// Crucial assertion: Events handled by BranchB or LeafB1/LeafB2/LeafA2 are NOT in active hierarchy
			assertFalse(TreeEvent.BranchBAction::class in allActiveEventsA1)
			assertFalse(TreeEvent.ToLeafB2::class in allActiveEventsA1)

			// Now transition to LeafB1 in BranchB:
			machine.send(TreeEvent.ToLeafB1)
			advanceTimeBy(1.milliseconds)

			val diagB1 = machine.inspect()
			val rootNodeB1 = diagB1.hierarchy[0]
			val branchBNodeB1 = diagB1.hierarchy[1]
			val leafB1Node = diagB1.hierarchy[2]

			assertEquals(setOf(TreeEvent.RootAction::class), rootNodeB1.acceptedEvents)
			assertEquals(setOf(TreeEvent.BranchBAction::class), branchBNodeB1.acceptedEvents)
			assertEquals(setOf(TreeEvent.ToLeafB2::class), leafB1Node.acceptedEvents)

			val allActiveEventsB1 = diagB1.hierarchy.flatMap { it.acceptedEvents }.toSet()
			// Now BranchB events are active, while BranchA events and LeafA1/LeafA2 events are absent
			assertTrue(TreeEvent.RootAction::class in allActiveEventsB1)
			assertTrue(TreeEvent.BranchBAction::class in allActiveEventsB1)
			assertTrue(TreeEvent.ToLeafB2::class in allActiveEventsB1)

			assertFalse(TreeEvent.BranchAAction::class in allActiveEventsB1)
			assertFalse(TreeEvent.ToLeafA2::class in allActiveEventsB1)
			assertFalse(TreeEvent.ToLeafB1::class in allActiveEventsB1)
		}

	@Test
	fun `Check deeply nested hierarchy traversal with 3 levels`() = runTest {
		val machine = stateMachine<DeepState, TreeEffect, TreeEvent>(
			scope = backgroundScope,
			initialState = DeepState.Level1.Level2.Level3(),
			started = SharingStarted.Eagerly,
		) {
			nestedState<DeepState.Level1> {
				nestedState<DeepState.Level1.Level2> {
					state<DeepState.Level1.Level2.Level3> {
						onEvent<TreeEvent.RootAction> { state, _ -> state }
					}
				}
			}
		}

		backgroundScope.launch { machine.collect() }
		advanceTimeBy(1.milliseconds)

		val diag = machine.inspect()
		assertEquals(4, diag.hierarchy.size)
		assertNull(diag.hierarchy[0].stateClass) // Root
		assertEquals(DeepState.Level1::class, diag.hierarchy[1].stateClass)
		assertEquals(DeepState.Level1.Level2::class, diag.hierarchy[2].stateClass)
		assertEquals(DeepState.Level1.Level2.Level3::class, diag.hierarchy[3].stateClass)
		assertEquals(setOf(TreeEvent.RootAction::class), diag.hierarchy[3].acceptedEvents)
	}

	@Test
	fun `Check running side effects diagnostics across hierarchy with custom keys and transitions`() = runTest {
		val machine = stateMachine<TreeState, TreeEffect, TreeEvent>(
			scope = backgroundScope,
			initialState = TreeState.BranchA.LeafA1("leaf-1"),
			started = SharingStarted.Eagerly,
		) {
			sideEffect(key = { "root-effect" }) {
				awaitCancellation()
			}

			nestedState<TreeState.BranchA> {
				sideEffect(key = { "branch-A-effect" }) {
					awaitCancellation()
				}

				state<TreeState.BranchA.LeafA1> {
					sideEffect(key = { "leaf-A1-effect-${it.value}" }) {
						awaitCancellation()
					}
					onEvent<TreeEvent.ToLeafA2> { _, _ -> TreeState.BranchA.LeafA2("leaf-2") }
					onEvent<TreeEvent.ToLeafB1> { _, _ -> TreeState.BranchB.LeafB1() }
				}

				state<TreeState.BranchA.LeafA2> {
					sideEffect(key = { "leaf-A2-effect-${it.value}" }) {
						awaitCancellation()
					}
					onEvent<TreeEvent.ToLeafB1> { _, _ -> TreeState.BranchB.LeafB1() }
				}
			}

			nestedState<TreeState.BranchB> {
				sideEffect(key = { "branch-B-effect" }) {
					awaitCancellation()
				}
				state<TreeState.BranchB.LeafB1> {
					sideEffect(key = { "leaf-B1-effect" }) {
						awaitCancellation()
					}
				}
			}
		}

		backgroundScope.launch { machine.collect() }
		advanceTimeBy(1.milliseconds)

		// 1. Initial State: LeafA1
		val diag1 = machine.inspect()
		assertEquals(listOf(RunningSideEffectDiagnostics("root-effect")), diag1.hierarchy[0].runningSideEffects)
		assertEquals(listOf(RunningSideEffectDiagnostics("branch-A-effect")), diag1.hierarchy[1].runningSideEffects)
		assertEquals(
			listOf(RunningSideEffectDiagnostics("leaf-A1-effect-leaf-1")),
			diag1.hierarchy[2].runningSideEffects,
		)

		// 2. Transition to LeafA2 within BranchA: branch effect remains, leaf effect changes
		machine.send(TreeEvent.ToLeafA2)
		advanceTimeBy(1.milliseconds)

		val diag2 = machine.inspect()
		assertEquals(listOf(RunningSideEffectDiagnostics("root-effect")), diag2.hierarchy[0].runningSideEffects)
		assertEquals(listOf(RunningSideEffectDiagnostics("branch-A-effect")), diag2.hierarchy[1].runningSideEffects)
		assertEquals(
			listOf(RunningSideEffectDiagnostics("leaf-A2-effect-leaf-2")),
			diag2.hierarchy[2].runningSideEffects,
		)

		// 3. Transition to BranchB.LeafB1: branch A effect cancelled, branch B & leaf B1 active
		machine.send(TreeEvent.ToLeafB1)
		advanceTimeBy(1.milliseconds)

		val diag3 = machine.inspect()
		assertEquals(listOf(RunningSideEffectDiagnostics("root-effect")), diag3.hierarchy[0].runningSideEffects)
		assertEquals(listOf(RunningSideEffectDiagnostics("branch-B-effect")), diag3.hierarchy[1].runningSideEffects)
		assertEquals(listOf(RunningSideEffectDiagnostics("leaf-B1-effect")), diag3.hierarchy[2].runningSideEffects)
	}

	@Test
	fun `Check completed side effects are excluded from running side effects in diagnostics`() = runTest {
		val machine = stateMachine<TestState, TestEffect, TestEvent>(
			scope = backgroundScope,
			initialState = TestState.StateA("init"),
			started = SharingStarted.Eagerly,
		) {
			state<TestState.StateA> {
				// Immediate non-suspending effect (completes quickly)
				sideEffect(key = { "completed-effect" }) {
					// completes immediately
				}
				// Long-running suspending effect
				sideEffect(key = { "active-effect" }) {
					awaitCancellation()
				}
			}
		}

		backgroundScope.launch { machine.collect() }
		advanceTimeBy(1.milliseconds)

		val diag = machine.inspect()
		val stateANode = diag.hierarchy.first { it.stateClass == TestState.StateA::class }

		// Only the active effect should be in runningSideEffects
		assertEquals(
			listOf(RunningSideEffectDiagnostics("active-effect")),
			stateANode.runningSideEffects,
		)
	}

	@Test
	fun `Check edge case - undefined state diagnostics`() = runTest {
		val machine = stateMachine<TreeState, TreeEffect, TreeEvent>(
			scope = backgroundScope,
			initialState = TreeState.BranchA.LeafA1(),
			started = SharingStarted.Eagerly,
		) {
			onEvent<TreeEvent.RootAction> { state, _ -> state }

			nestedState<TreeState.BranchA> {
				state<TreeState.BranchA.LeafA1> {
					onEvent<TreeEvent.ToUndefined> { _, _ -> TreeState.Undefined() }
				}
			}
		}

		backgroundScope.launch { machine.collect() }
		advanceTimeBy(1.milliseconds)

		// Transition to undefined state
		machine.send(TreeEvent.ToUndefined)
		advanceTimeBy(1.milliseconds)

		val diag = machine.inspect()
		assertEquals(TreeState.Undefined(), diag.currentState)
		assertTrue(diag.isActive)
		// For an undefined state, hierarchy should contain only the root machine definition
		assertEquals(1, diag.hierarchy.size)
		assertNull(diag.hierarchy[0].stateClass)
		assertEquals(setOf(TreeEvent.RootAction::class), diag.hierarchy[0].acceptedEvents)
	}

	@Test
	fun `Check edge case - empty state machine definition`() = runTest {
		val machine = stateMachine<TestState, TestEffect, TestEvent>(
			scope = backgroundScope,
			initialState = TestState.StateA("init"),
			started = SharingStarted.Eagerly,
		) {}

		backgroundScope.launch { machine.collect() }
		advanceTimeBy(1.milliseconds)

		val diag = machine.inspect()
		assertEquals(TestState.StateA("init"), diag.currentState)
		assertTrue(diag.isActive)
		assertEquals(1, diag.hierarchy.size)
		assertNull(diag.hierarchy[0].stateClass)
		assertTrue(diag.hierarchy[0].acceptedEvents.isEmpty())
		assertTrue(diag.hierarchy[0].runningSideEffects.isEmpty())
	}

	@Test
	fun `Check edge case - multiple side effects and multiple event transitions on a single node`() = runTest {
		val machine = stateMachine<TestState, TestEffect, TestEvent>(
			scope = backgroundScope,
			initialState = TestState.StateA("init"),
			started = SharingStarted.Eagerly,
		) {
			state<TestState.StateA> {
				onEvent<TestEvent.MoveForward> { state, _ -> state }
				onEvent<TestEvent.Append> { state, _ -> state }
				onEvent<TestEvent.Close> { state, _ -> state }

				sideEffect(key = { "effect-1" }) { awaitCancellation() }
				sideEffect(key = { "effect-2" }) { awaitCancellation() }
				sideEffect(key = { 42 }) { awaitCancellation() }
			}
		}

		backgroundScope.launch { machine.collect() }
		advanceTimeBy(1.milliseconds)

		val diag = machine.inspect()
		val stateANode = diag.hierarchy.first { it.stateClass == TestState.StateA::class }

		assertEquals(
			setOf(TestEvent.MoveForward::class, TestEvent.Append::class, TestEvent.Close::class),
			stateANode.acceptedEvents,
		)
		assertEquals(
			listOf(
				RunningSideEffectDiagnostics("effect-1"),
				RunningSideEffectDiagnostics("effect-2"),
				RunningSideEffectDiagnostics(42),
			),
			stateANode.runningSideEffects,
		)
	}

	@Test
	fun `Check restart collection restores diagnostic isActive and running side effects`() = runTest {
		val machine = stateMachine<TestState, TestEffect, TestEvent>(
			scope = backgroundScope,
			initialState = TestState.StateA("init"),
			started = SharingStarted.WhileSubscribed(),
		) {
			state<TestState.StateA> {
				sideEffect(key = { "restartable-effect" }) {
					awaitCancellation()
				}
			}
		}

		val job1 = backgroundScope.launch { machine.collect() }
		advanceTimeBy(1.milliseconds)

		val diag1 = machine.inspect()
		assertTrue(diag1.isActive)
		val stateANode1 = diag1.hierarchy.first { it.stateClass == TestState.StateA::class }
		assertEquals(listOf(RunningSideEffectDiagnostics("restartable-effect")), stateANode1.runningSideEffects)

		// Stop collection
		job1.cancel()
		advanceTimeBy(1.milliseconds)

		val diag2 = machine.inspect()
		assertFalse(diag2.isActive)
		val stateANode2 = diag2.hierarchy.first { it.stateClass == TestState.StateA::class }
		assertTrue(stateANode2.runningSideEffects.isEmpty())

		// Restart collection
		backgroundScope.launch { machine.collect() }
		advanceTimeBy(1.milliseconds)

		val diag3 = machine.inspect()
		assertTrue(diag3.isActive)
		val stateANode3 = diag3.hierarchy.first { it.stateClass == TestState.StateA::class }
		assertEquals(listOf(RunningSideEffectDiagnostics("restartable-effect")), stateANode3.runningSideEffects)
	}

	@Test
	fun `Check default side effect key uses state instance in diagnostics`() = runTest {
		val initialState = TestState.StateA("default-key-state")
		val machine = stateMachine<TestState, TestEffect, TestEvent>(
			scope = backgroundScope,
			initialState = initialState,
			started = SharingStarted.Eagerly,
		) {
			state<TestState.StateA> {
				sideEffect {
					awaitCancellation()
				}
			}
		}

		backgroundScope.launch { machine.collect() }
		advanceTimeBy(1.milliseconds)

		val diag = machine.inspect()
		val stateANode = diag.hierarchy.first { it.stateClass == TestState.StateA::class }
		assertEquals(
			listOf(RunningSideEffectDiagnostics(key = initialState)),
			stateANode.runningSideEffects,
		)
	}

	@Test
	fun `Check event shadowing across parent and child nodes in diagnostics`() = runTest {
		val machine = stateMachine<TreeState, TreeEffect, TreeEvent>(
			scope = backgroundScope,
			initialState = TreeState.BranchA.LeafA1(),
			started = SharingStarted.Eagerly,
		) {
			onEvent<TreeEvent.RootAction> { state, _ -> state }

			nestedState<TreeState.BranchA> {
				onEvent<TreeEvent.RootAction> { state, _ -> state }

				state<TreeState.BranchA.LeafA1> {
					onEvent<TreeEvent.RootAction> { state, _ -> state }
				}
			}
		}

		backgroundScope.launch { machine.collect() }
		advanceTimeBy(1.milliseconds)

		val diag = machine.inspect()
		assertEquals(3, diag.hierarchy.size)
		// Each node in the active hierarchy accurately reports its own declared accepted events
		assertEquals(setOf(TreeEvent.RootAction::class), diag.hierarchy[0].acceptedEvents)
		assertEquals(setOf(TreeEvent.RootAction::class), diag.hierarchy[1].acceptedEvents)
		assertEquals(setOf(TreeEvent.RootAction::class), diag.hierarchy[2].acceptedEvents)
	}
}
