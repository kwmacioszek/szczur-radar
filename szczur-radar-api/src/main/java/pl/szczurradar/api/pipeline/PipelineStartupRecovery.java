package pl.szczurradar.api.pipeline;

import java.util.List;
import java.util.UUID;

import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.SmartInitializingSingleton;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnWebApplication;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

import pl.szczurradar.api.alerts.AlertEvent;
import pl.szczurradar.api.alerts.OperatorAlertQueue;
import pl.szczurradar.api.notifications.RunNotifications;
import pl.szczurradar.api.pipeline.run.InterruptionCause;
import pl.szczurradar.api.pipeline.state.PostTransitions;
import pl.szczurradar.api.pipeline.state.RunRecorder;
import pl.szczurradar.api.posts.PostFacts;

/**
 * At start-up, runs that nobody finished (queued or running when a deploy or restart stopped their
 * instance) become {@code interrupted} with their open steps closed, and every post still
 * {@code assessing} without a queued or running run is put back without an attempt — {@code stored}
 * when it never failed, otherwise {@code failed} — in one transaction. That includes a post claimed
 * just as its run was interrupted by a stopping instance. Without it the "one running run" index would
 * block every later run. The posts are taken by the next retry run.
 *
 * <p>A run queued by another deployment than this one ({@code RAILWAY_DEPLOYMENT_ID}) was interrupted
 * by a new deployment ({@link InterruptionCause#DEPLOY}: Railway stops the old one only once the new one
 * runs); any other — the same deployment, or an unknown one — by a restart
 * ({@link InterruptionCause#RESTART}). After the transaction is committed, every run it interrupted is
 * reported to {@link RunNotifications#runEnded}, which notifies the admins; a failure there is logged
 * and never stops the start.
 *
 * <p>It runs before the web server accepts its first connection: it marks every queued or running
 * run interrupted without asking who created it, so a run created by an earlier request — e.g. the
 * daily cron's {@code POST /internal/pipeline-runs/daily}, which is often the very request that wakes
 * the sleeping API — would be interrupted a moment after it was queued. Spring Boot opens the web
 * server's connector when the context's lifecycle starts, after every singleton is instantiated; this
 * runs in {@link #afterSingletonsInstantiated()}, before that (a test checks the order). An
 * unreachable database therefore delays the opening of the port by the connection timeout twice: the
 * recovery of runs and then the writing of the missing facts each try it.
 *
 * <p>Only in the server (a web application): operator commands such as the pre-deploy {@code migrate}
 * start the same context without a web server, and must neither interrupt the run an older instance is
 * still executing nor read tables before migrating them. A failure (e.g. the database not reachable
 * yet) is logged, raised to the operator ({@link AlertEvent#RECOVERY_FAILED}) and does not stop the
 * server, which starts without its database too; unfinished runs then block new ones until the next
 * start, or until the next request to start runs cleans them up as orphans.
 *
 * <p>After the runs, whatever their recovery's result, the assessed posts without facts get them
 * ({@link #projectMissingFacts()}, each post's in a statement of its own, with its own alert).
 */
@Component
@ConditionalOnWebApplication
public class PipelineStartupRecovery implements SmartInitializingSingleton {

	private static final Logger log = LoggerFactory.getLogger(PipelineStartupRecovery.class);

	private final RunRecorder recorder;

	private final PostTransitions transitions;

	private final RunNotifications notifications;

	private final PostFacts facts;

	private final TransactionTemplate transaction;

	private final OperatorAlertQueue alerts;

	/** This instance's deployment, {@code null} when unknown (locally, in tests). */
	private final @Nullable String deploymentId;

	PipelineStartupRecovery(RunRecorder recorder, PostTransitions transitions, RunNotifications notifications,
			PostFacts facts, TransactionTemplate transaction, OperatorAlertQueue alerts,
			@Value("${RAILWAY_DEPLOYMENT_ID:}") @Nullable String deploymentId) {
		this.recorder = recorder;
		this.transitions = transitions;
		this.notifications = notifications;
		this.facts = facts;
		this.transaction = transaction;
		this.alerts = alerts;
		this.deploymentId = deploymentId == null || deploymentId.isBlank() ? null : deploymentId;
	}

	/** At start-up, before the web server opens its port: the runs, then the posts' missing facts. */
	@Override
	public void afterSingletonsInstantiated() {
		recover();
		projectMissingFacts();
	}

	/** @return the runs marked interrupted */
	public List<UUID> recover() {
		List<UUID> interrupted;
		try {
			interrupted = transaction.execute(status -> {
				List<UUID> ids = recorder.interruptAll(deploymentId);
				int released = transitions.releaseOrphans();
				if (released > 0) {
					log.warn("Put back {} post(s) left assessing by unfinished runs", released);
				}
				return ids;
			});
		}
		catch (RuntimeException ex) {
			log.error("Start-up recovery of pipeline runs failed; unfinished runs block new ones until the next start",
					ex);
			alerts.raise(AlertEvent.RECOVERY_FAILED, null, "Start-up recovery of pipeline runs failed ("
					+ ex.getClass().getName() + "); unfinished runs block new ones until the next start, or until"
					+ " a request to start runs cleans them up after PIPELINE_STALL_TIMEOUT; details in the API log");
			return List.of();
		}
		if (!interrupted.isEmpty()) {
			log.warn("Marked {} unfinished pipeline run(s) interrupted: {}", interrupted.size(), interrupted);
		}
		// After the commit: the notifications read the interrupted runs.
		interrupted.forEach(notifications::runEnded);
		return interrupted;
	}

	/**
	 * Writes the facts of every assessed post that has none ({@link PostFacts#projectMissing}), after
	 * {@link #recover()} whatever its result: an older instance still running during a deploy stores assessments
	 * without facts, and such a post would be missing from the list of posts and the catalogue of targets. No
	 * transaction around it: each post's facts commit on their own, so a post whose facts the database refuses
	 * stays without them while the others get theirs. A refusal, or a failure that ends the writing (the database
	 * gone), is logged and raised to the operator ({@link AlertEvent#POST_FACTS_FAILED}: not
	 * {@code RECOVERY_FAILED}, which tells of the runs, and which the queue would drop as a repeat when both fail);
	 * it stops neither the start nor what {@link #recover()} did, and every start tries again.
	 *
	 * @return how many posts got their facts (0 after a failure that ended the writing)
	 */
	public int projectMissingFacts() {
		PostFacts.Missing missing;
		try {
			missing = facts.projectMissing();
		}
		catch (RuntimeException ex) {
			log.error("Writing the facts of assessed posts without them failed at start-up; those still without them are"
					+ " not in the list of posts nor in the catalogue of targets until a later start writes them", ex);
			alerts.raise(AlertEvent.POST_FACTS_FAILED, null, "Writing the facts of assessed posts without them"
					+ " failed at start-up (" + ex.getClass().getName() + "); those still without them are not in the"
					+ " list of posts nor in the catalogue of targets until a later start writes them; details in the"
					+ " API log");
			return 0;
		}
		if (missing.written() > 0) {
			log.warn("Wrote the facts of {} assessed post(s) without them (assessed by an older instance, e.g. during a"
					+ " deploy)", missing.written());
		}
		List<PostFacts.Refusal> refused = missing.refused();
		if (!refused.isEmpty()) {
			DataIntegrityViolationException first = refused.getFirst().cause();
			log.error("The database refused the facts of {} assessed post(s) at start-up: {}; they are not in the list of"
					+ " posts nor in the catalogue of targets, the other posts got theirs, and every start tries again;"
					+ " the first refusal:", refused.size(), refused.stream().map(PostFacts.Refusal::postId).toList(),
					first);
			alerts.raise(AlertEvent.POST_FACTS_FAILED, null, "The database refused the facts of " + refused.size()
					+ " assessed post(s) at start-up (" + first.getClass().getName() + "); they are not in the list of"
					+ " posts nor in the catalogue of targets, the other posts got theirs, and every start tries again;"
					+ " the posts and the refusal in the API log");
		}
		return missing.written();
	}

}
