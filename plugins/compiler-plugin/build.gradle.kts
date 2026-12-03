plugins {
	alias(libs.plugins.kotlin.jvm)
	alias(libs.plugins.klitsie.publishing)
	alias(libs.plugins.kotlinxKover)
}

group = "dev.klitsie.statemachine"

stateMachinePublishing {
	artifactId = "compiler-plugin"
	name = "State Machine Compiler Plugin"
	description = "Checks the safety of any statemachine that is written with the library."
}

sourceSets {
	main {
		java.setSrcDirs(listOf("src"))
		resources.setSrcDirs(listOf("resources"))
	}
	test {
		java.setSrcDirs(listOf("test"))
		resources.setSrcDirs(listOf("test/resources"))
	}
}

dependencies {
	compileOnly(libs.kotlin.compiler.embeddable)
	testImplementation(libs.kotlin.test)
	testImplementation(libs.junit)
	testImplementation(libs.kotlin.compile.testing)
	testImplementation(projects.statemachineCore)
	testImplementation(libs.kotlinx.coroutinesCore)
}

// TODO: Currently, the Kover instrumentation breaks the tests. We should re-enable once this is fixed.
kover {
	currentProject {
		instrumentation {
			disabledForTestTasks.add("test")
		}
	}
}

kotlin {
	compilerOptions {
		optIn.add("org.jetbrains.kotlin.compiler.plugin.ExperimentalCompilerApi")
		optIn.add("org.jetbrains.kotlin.ir.symbols.UnsafeDuringIrConstructionAPI")
		freeCompilerArgs.set(listOf("-Xcontext-parameters"))
	}
}
