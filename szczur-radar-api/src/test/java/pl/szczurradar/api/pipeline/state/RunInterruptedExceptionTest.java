package pl.szczurradar.api.pipeline.state;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.UUID;

import org.junit.jupiter.api.Test;

import pl.szczurradar.api.pipeline.run.RunStep;

class RunInterruptedExceptionTest {

	private static final UUID RUN = UUID.fromString("00000000-0000-4000-8000-000000000042");

	/**
	 * The message is what PipelineRunService.execute logs at INFO for a stopped run: it names the step and the run, also
	 * with a cause, which is kept.
	 */
	@Test
	void theMessageNamesTheStepAndTheRunAndTheCauseIsKept() {
		IllegalStateException cause = new IllegalStateException("interrupted");

		assertThat(new RunInterruptedException(RUN, RunStep.ASSESS)).hasMessage(
				"the run's thread was interrupted during assess (run 00000000-0000-4000-8000-000000000042)");
		assertThat(new RunInterruptedException(RUN, RunStep.FETCH, cause))
			.hasMessage("the run's thread was interrupted during fetch (run 00000000-0000-4000-8000-000000000042)")
			.hasCause(cause);
	}

}
