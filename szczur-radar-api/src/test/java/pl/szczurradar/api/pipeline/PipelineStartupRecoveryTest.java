package pl.szczurradar.api.pipeline;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import java.util.List;
import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.transaction.support.TransactionTemplate;

import pl.szczurradar.api.alerts.AlertEvent;
import pl.szczurradar.api.alerts.OperatorAlertQueue;
import pl.szczurradar.api.notifications.RunNotifications;
import pl.szczurradar.api.pipeline.state.PostTransitions;
import pl.szczurradar.api.pipeline.state.RunRecorder;
import pl.szczurradar.api.posts.PostFacts;

/**
 * {@link PipelineStartupRecovery} whose transaction fails (e.g. the database not reachable yet), which
 * {@code PipelineStartupRecoveryIT} cannot stage: logged, raised to the operator once, nobody notified,
 * and the start goes on; and the posts' missing facts, written after the runs' recovery whatever its result and
 * outside a transaction, with an alert of their own when the writing fails or the database refuses some posts.
 */
@ExtendWith(OutputCaptureExtension.class)
class PipelineStartupRecoveryTest {

	private final TransactionTemplate transaction = mock(TransactionTemplate.class);

	private final RunNotifications notifications = mock(RunNotifications.class);

	private final PostFacts facts = mock(PostFacts.class);

	private final OperatorAlertQueue alerts = mock(OperatorAlertQueue.class);

	private final PipelineStartupRecovery recovery = new PipelineStartupRecovery(mock(RunRecorder.class),
			mock(PostTransitions.class), notifications, facts, transaction, alerts, null);

	@Test
	void aFailedRecoveryIsLoggedAndRaisedAndTheStartGoesOn(CapturedOutput output) {
		when(transaction.execute(any())).thenThrow(new DataAccessResourceFailureException("connection refused"));

		assertThat(recovery.recover()).isEmpty();

		assertThat(output).contains("ERROR", "Start-up recovery of pipeline runs failed");
		verify(alerts).raise(eq(AlertEvent.RECOVERY_FAILED), isNull(),
				argThat(detail -> detail.contains(DataAccessResourceFailureException.class.getName())
						&& !detail.contains("connection refused")));
		verify(alerts, times(1)).raise(any(), any(), any());
		verifyNoInteractions(notifications);
	}

	@Test
	void factsThatCannotBeWrittenAreLoggedAndRaisedOnTheirOwnAndTheStartGoesOn(CapturedOutput output) {
		when(facts.projectMissing()).thenThrow(new DataAccessResourceFailureException("connection refused"));

		assertThat(recovery.projectMissingFacts()).isZero();

		assertThat(output).contains("ERROR", "Writing the facts of assessed posts without them failed at start-up");
		verify(alerts).raise(eq(AlertEvent.POST_FACTS_FAILED), isNull(),
				argThat(detail -> detail.contains(DataAccessResourceFailureException.class.getName())
						&& detail.contains("details in the API log") && !detail.contains("connection refused")));
		verify(alerts, times(1)).raise(any(), any(), any());
	}

	@Test
	void aPostWhoseFactsTheDatabaseRefusesIsReportedAndTheOthersAreWritten(CapturedOutput output) {
		UUID refusedPost = UUID.randomUUID();
		when(facts.projectMissing()).thenReturn(new PostFacts.Missing(3, List.of(new PostFacts.Refusal(refusedPost,
				new DataIntegrityViolationException("violates check constraint \"ck_post_targets_kind\""
						+ " in INSERT INTO post_targets")))));

		assertThat(recovery.projectMissingFacts()).isEqualTo(3);

		assertThat(output).contains("WARN", "Wrote the facts of 3 assessed post(s) without them")
			.contains("ERROR", "The database refused the facts of 1 assessed post(s) at start-up: [" + refusedPost + "]",
					"ck_post_targets_kind");
		verify(alerts).raise(eq(AlertEvent.POST_FACTS_FAILED), isNull(),
				argThat(detail -> detail.contains("refused the facts of 1 assessed post(s)")
						&& detail.contains(DataIntegrityViolationException.class.getName())
						&& !detail.contains("ck_post_targets_kind") && !detail.contains(refusedPost.toString())));
		verify(alerts, times(1)).raise(any(), any(), any());
	}

	@Test
	void theFactsAreWrittenOutsideATransactionSoARefusalCannotAbortTheOthers() {
		// In a Postgres transaction a refused statement aborts it, and every later post's facts with it.
		when(facts.projectMissing()).thenReturn(new PostFacts.Missing(1, List.of()));

		recovery.projectMissingFacts();

		verify(facts).projectMissing();
		verifyNoInteractions(transaction);
	}

	@Test
	void theFactsAreWrittenAfterAFailedRecoveryOfTheRuns(CapturedOutput output) {
		when(transaction.execute(any())).thenThrow(new DataAccessResourceFailureException("connection refused"));
		when(facts.projectMissing()).thenReturn(new PostFacts.Missing(2, List.of()));

		recovery.afterSingletonsInstantiated();

		verify(facts).projectMissing();
		verify(alerts).raise(eq(AlertEvent.RECOVERY_FAILED), isNull(), any());
		verify(alerts, never()).raise(eq(AlertEvent.POST_FACTS_FAILED), any(), any());
		assertThat(output).contains("WARN", "Wrote the facts of 2 assessed post(s) without them");
	}

	@Test
	void noPostWithoutFactsLogsNothing(CapturedOutput output) {
		when(facts.projectMissing()).thenReturn(new PostFacts.Missing(0, List.of()));

		assertThat(recovery.projectMissingFacts()).isZero();

		assertThat(output).doesNotContain("Wrote the facts").doesNotContain("refused the facts");
		verifyNoInteractions(alerts);
	}

}
