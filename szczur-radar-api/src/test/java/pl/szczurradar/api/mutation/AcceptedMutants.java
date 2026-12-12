package pl.szczurradar.api.mutation;

import java.util.List;

/**
 * The surviving mutants of the core accepted with a reason (S-45). PIT mutates the core's classes (the list is in the
 * profile {@code mutation} of {@code pom.xml}) and {@code SurvivingMutantsTest} compares its report with this
 * registry after every {@code ./mvnw -Pmutation test}.
 * <p>
 * The rule: a mutant that survives ({@code SURVIVED} or {@code NO_COVERAGE}) is killed by a test of behavior, or it
 * gets an entry here with a concrete reason starting with its category:
 * <ul>
 * <li>{@code równoważny:} — why the behavior does not change;</li>
 * <li>{@code obronny:} — a branch the input contract makes unreachable, naming the place that rules it out;</li>
 * <li>{@code tekst:} — the mutant changes only the text of a message that is no contract.</li>
 * </ul>
 * An entry whose mutant no longer survives (killed, timed out, gone) fails the guard, so the registry does not rot.
 * When an entry turns needless in a change that did not touch its class, its mutant's status depends on PIT's
 * run rather than on the tests (a class initializer that ran earlier in PIT's minion, a race between threads): take
 * its method out of PIT ({@code excludedMethods} in {@code pom.xml}, with the reason in a comment, as for
 * {@code OutputParser.readSchemaText}) instead of adding the entry back.
 * <p>
 * An entry is the mutant's identity without its line ({@link MutantKey}); the guard prints a surviving mutant without
 * an entry as an entry ready to paste, its line in a comment. One entry answers for one mutant: the same key on two
 * lines needs two entries. A lambda's method is written without its number ({@code lambda$name}, not
 * {@code lambda$name$0}), also in the description.
 */
final class AcceptedMutants {

	/** The entries; an array, so each pasted entry may end with a comma. */
	private static final AcceptedMutant[] ENTRIES = {
		// agents.assessor (S-45 phase 3)
		AcceptedMutant.of("pl.szczurradar.api.agents.assessor.AssessmentResult", "callFailed",
				"()Z",
				"org.pitest.mutationtest.engine.gregor.mutators.RemoveConditionalMutator_EQUAL_IF",
				"removed conditional - replaced equality check with true",
				"równoważny: the status check dropped: the constructor gives an ok result no failure class (failureClass == null), so the next check is already false for it (AssessmentResult.java:45-47)"),
		AcceptedMutant.of("pl.szczurradar.api.agents.assessor.AssessmentResult", "callFailed",
				"()Z",
				"org.pitest.mutationtest.engine.gregor.mutators.RemoveConditionalMutator_EQUAL_IF",
				"removed conditional - replaced equality check with true",
				"równoważny: the null check dropped: the constructor gives every failed result a failure class and status == FAILED is checked first, so failureClass is never null here (AssessmentResult.java:48-50)"),
		AcceptedMutant.of("pl.szczurradar.api.agents.assessor.validation.OutputParser", "parse",
				"(Ljava/lang/String;)Lpl/szczurradar/api/agents/assessor/validation/OutputParser$Result;",
				"org.pitest.mutationtest.engine.gregor.mutators.returns.NullReturnValsMutator",
				"replaced return value with null for pl/szczurradar/api/agents/assessor/validation/OutputParser::parse",
				"obronny: the mapping catch after the schema check: JSON the V2 schema accepted always maps to the records, because ContractSchemaTest keeps the records and the schema the same shape (properties, order, enums, limits)"),
		AcceptedMutant.of("pl.szczurradar.api.agents.assessor.validation.StanceTable", "assertiveness",
				"()Lpl/szczurradar/api/agents/assessor/validation/StanceTable$AssertivenessPresence;",
				"org.pitest.mutationtest.engine.gregor.mutators.returns.NullReturnValsMutator",
				"replaced return value with null for pl/szczurradar/api/agents/assessor/validation/StanceTable::assertiveness",
				"tekst: its only reader is the message of a D12 violation (StanceAssertivenessRule: \"null\" or \"hedged or unhedged\"); allowsAssertiveness reads the field itself"),
		AcceptedMutant.of("pl.szczurradar.api.agents.assessor.validation.StanceTable", "allowsClaimIdCount",
				"(I)Z",
				"org.pitest.mutationtest.engine.gregor.mutators.RemoveConditionalMutator_ORDER_IF",
				"removed conditional - replaced comparison check with true",
				"równoważny: count >= 0 of the ALLOWED row dropped: its only caller passes stance.claimIds().size(), a list size that is never negative (the bound count <= 4 of the same row is killed in ContractV2RulesTest)"),
		AcceptedMutant.of("pl.szczurradar.api.agents.assessor.validation.rules.IrrelevantHasNoContentRule", "check",
				"(Lpl/szczurradar/api/agents/assessor/contract/AssessmentInputV1;Lpl/szczurradar/api/agents/assessor/contract/AssessmentOutputV2;)Ljava/util/List;",
				"org.pitest.mutationtest.engine.gregor.mutators.returns.EmptyObjectReturnValsMutator",
				"replaced return value with Collections.emptyList for pl/szczurradar/api/agents/assessor/validation/rules/IrrelevantHasNoContentRule::check",
				"równoważny: the early return of a relevant output returns the list just created and still empty; RuleBasedValidator only reads it (addAll)"),
		AcceptedMutant.of("pl.szczurradar.api.agents.assessor.validation.rules.QuotedText", "resolvesToText",
				"(Lpl/szczurradar/api/agents/assessor/contract/AssessmentInputV1;)Z",
				"org.pitest.mutationtest.engine.gregor.mutators.RemoveConditionalMutator_EQUAL_IF",
				"removed conditional - replaced equality check with true",
				"równoważny: the D7 check (normalized quote not empty) dropped from D6's filter: a quote empty after normalization is the empty string, which every normalized field contains, so D6 reports it neither way (D7 does); the other check of the line (resolves) is killed by an NPE on a missing field"),
		AcceptedMutant.of("pl.szczurradar.api.agents.assessor.validation.rules.QuotedText", "location",
				"()Ljava/lang/String;",
				"org.pitest.mutationtest.engine.gregor.mutators.returns.EmptyObjectReturnValsMutator",
				"replaced return value with \"\" for pl/szczurradar/api/agents/assessor/validation/rules/QuotedText::location",
				"tekst: location() is read only for the messages of D5 and D6 violations (\"quoted field item.body does not exist\"); rule, path and class stay"),
		AcceptedMutant.of("pl.szczurradar.api.agents.assessor.validation.rules.StanceAssertivenessRule", "check",
				"(Lpl/szczurradar/api/agents/assessor/contract/AssessmentInputV1;Lpl/szczurradar/api/agents/assessor/contract/AssessmentOutputV2;)Ljava/util/List;",
				"org.pitest.mutationtest.engine.gregor.mutators.RemoveConditionalMutator_EQUAL_ELSE",
				"removed conditional - replaced equality check with false",
				"tekst: the choice between \"null\" and \"hedged or unhedged\" in the D12 violation's message; whether D12 fires, its path and class do not change"),
		AcceptedMutant.of("pl.szczurradar.api.agents.assessor.validation.rules.StanceAssertivenessRule", "check",
				"(Lpl/szczurradar/api/agents/assessor/contract/AssessmentInputV1;Lpl/szczurradar/api/agents/assessor/contract/AssessmentOutputV2;)Ljava/util/List;",
				"org.pitest.mutationtest.engine.gregor.mutators.RemoveConditionalMutator_EQUAL_IF",
				"removed conditional - replaced equality check with true",
				"tekst: the choice between \"null\" and \"hedged or unhedged\" in the D12 violation's message; whether D12 fires, its path and class do not change"),
		// pipeline: the run service and the watchdog (S-45 phase 4)
		AcceptedMutant.of("pl.szczurradar.api.pipeline.PipelineRunService", "cleanUpOrphans",
				"()V",
				"org.pitest.mutationtest.engine.gregor.mutators.RemoveConditionalMutator_EQUAL_ELSE",
				"removed conditional - replaced equality check with false",
				"obronny: orphans == null never holds: TransactionTemplate.execute returns its callback's result, and the callback of cleanUpOrphans returns new Orphans(...) on every path (a failure throws into the catch above); the check only answers execute's @Nullable signature"),
		AcceptedMutant.of("pl.szczurradar.api.pipeline.PipelineRunService", "lambda$lock",
				"(Ljava/sql/ResultSet;I)Ljava/lang/Boolean;",
				"org.pitest.mutationtest.engine.gregor.mutators.returns.BooleanFalseReturnValsMutator",
				"replaced Boolean return with False for pl/szczurradar/api/pipeline/PipelineRunService::lambda$lock",
				"równoważny: lock() discards what single() returns: pg_advisory_xact_lock returns void, and the row mapper only gives single() its one row, true or false alike (the lock itself, its statement and key, is pinned in PipelineRunServiceTest)"),
		AcceptedMutant.of("pl.szczurradar.api.pipeline.PipelineRunService", "execute",
				"(Ljava/util/UUID;)V",
				"org.pitest.mutationtest.engine.gregor.mutators.RemoveConditionalMutator_EQUAL_ELSE",
				"removed conditional - replaced equality check with false",
				"równoważny: the executor.isShutdown() operand of the catch's stopping check dropped: the executor is private and shut down only by onClose's finally, after its first statement set the volatile stopping, so isShutdown() is never true while this.stopping is false"),
		AcceptedMutant.of("pl.szczurradar.api.pipeline.PipelineRunService", "execute",
				"(Ljava/util/UUID;)V",
				"org.pitest.mutationtest.engine.gregor.mutators.RemoveConditionalMutator_EQUAL_IF",
				"removed conditional - replaced equality check with true",
				"równoważny: in the finally copy of the try's normal end, the interrupted operand of stop = interrupted || this.stopping treated as false: interrupted is set only in the catch when this.stopping or executor.isShutdown() held, both of which imply this.stopping (set first in onClose and never reset), so stop is the same"),
		AcceptedMutant.of("pl.szczurradar.api.pipeline.PipelineRunService", "execute",
				"(Ljava/util/UUID;)V",
				"org.pitest.mutationtest.engine.gregor.mutators.RemoveConditionalMutator_EQUAL_IF",
				"removed conditional - replaced equality check with true",
				"równoważny: in the finally copy of the catch of a RuntimeException, the interrupted operand of stop = interrupted || this.stopping treated as false: interrupted is set only in the catch when this.stopping or executor.isShutdown() held, both of which imply this.stopping (set first in onClose and never reset), so stop is the same"),
		AcceptedMutant.of("pl.szczurradar.api.pipeline.PipelineRunService", "execute",
				"(Ljava/util/UUID;)V",
				"org.pitest.mutationtest.engine.gregor.mutators.RemoveConditionalMutator_EQUAL_IF",
				"removed conditional - replaced equality check with true",
				"równoważny: in the finally copy run for an Error escaping the try, the interrupted operand of stop = interrupted || this.stopping treated as false: interrupted is set only in the catch when this.stopping or executor.isShutdown() held, both of which imply this.stopping (set first in onClose and never reset), so stop is the same"),
		AcceptedMutant.of("pl.szczurradar.api.pipeline.PipelineRunService", "execute",
				"(Ljava/util/UUID;)V",
				"org.pitest.mutationtest.engine.gregor.mutators.RemoveConditionalMutator_EQUAL_IF",
				"removed conditional - replaced equality check with true",
				"równoważny: in the finally copy of the try's normal end, the interrupted operand of the restore condition treated as false: on this path the catch never ran, so interrupted is still false (the same operand in the catch's copy is killed in PipelineRunServiceTest.howARunEndsDecidesWhetherItIsClosedHereAndWhetherTheInterruptIsKept)"),
		AcceptedMutant.of("pl.szczurradar.api.pipeline.PipelineRunService", "execute",
				"(Ljava/util/UUID;)V",
				"org.pitest.mutationtest.engine.gregor.mutators.RemoveConditionalMutator_EQUAL_IF",
				"removed conditional - replaced equality check with true",
				"obronny: in the finally's catch-all copy (an Error escaping the try, or anything thrown inside the catch), the interrupted operand of the restore condition treated as false: interrupted is true on this path only when the catch threw after interrupted = true (PipelineRunService.java:354), where only log.info and log.debug follow (:355-356); an Error from the try leaves it false (the same operand in the catch's copy is killed in PipelineRunServiceTest.howARunEndsDecidesWhetherItIsClosedHereAndWhetherTheInterruptIsKept)"),
		AcceptedMutant.of("pl.szczurradar.api.pipeline.PipelineRunService", "stillRunning",
				"(Ljava/util/UUID;Ljava/lang/RuntimeException;)Z",
				"org.pitest.mutationtest.engine.gregor.mutators.returns.BooleanTrueReturnValsMutator",
				"replaced boolean return with true for pl/szczurradar/api/pipeline/PipelineRunService::stillRunning",
				"równoważny: the return of the second failed read, `return true` kept by javac in a local across the finally: the value replaced is always true already"),
		AcceptedMutant.of("pl.szczurradar.api.pipeline.PipelineRunService", "lambda$onClose",
				"(Ljava/util/List;Lorg/springframework/transaction/TransactionStatus;)Ljava/util/List;",
				"org.pitest.mutationtest.engine.gregor.mutators.returns.EmptyObjectReturnValsMutator",
				"replaced return value with Collections.emptyList for pl/szczurradar/api/pipeline/PipelineRunService::lambda$onClose",
				"równoważny: onClose discards what its transaction returns; the interrupted ids are used only inside the callback (releaseAll), and the notifications go to every run of its own (mine)"),
		AcceptedMutant.of("pl.szczurradar.api.pipeline.RunWatchdog", "checkInterval",
				"(Ljava/time/Duration;)Ljava/time/Duration;",
				"org.pitest.mutationtest.engine.gregor.mutators.ConditionalsBoundaryMutator",
				"changed conditional boundary",
				"równoważny: interval >= MAX_CHECK_INTERVAL instead of >: at equality it returns MAX_CHECK_INTERVAL, the same Duration as the interval itself"),
		AcceptedMutant.of("pl.szczurradar.api.pipeline.RunWatchdog", "checkInterval",
				"(Ljava/time/Duration;)Ljava/time/Duration;",
				"org.pitest.mutationtest.engine.gregor.mutators.ConditionalsBoundaryMutator",
				"changed conditional boundary",
				"równoważny: interval <= MIN_CHECK_INTERVAL instead of <: at equality it returns MIN_CHECK_INTERVAL, the same Duration as the interval itself"),
		// pipeline.assess and pipeline.flow (S-45 phase 4)
		AcceptedMutant.of("pl.szczurradar.api.pipeline.flow.RunFlow$AssessedBatch", "status",
				"()Lpl/szczurradar/api/pipeline/run/RunStatus;",
				"org.pitest.mutationtest.engine.gregor.mutators.RemoveConditionalMutator_EQUAL_IF",
				"removed conditional - replaced equality check with true",
				"obronny: the dead == 0 check dropped: dead posts are counted among failed (ConcurrentAssessmentDispatcher.dispatch adds failed++ for every failed result and dead only for those), so dead > 0 implies failed > 0 and the failed == 0 check already makes the run partial"),
	};

	private AcceptedMutants() {
	}

	static List<AcceptedMutant> entries() {
		return List.of(ENTRIES);
	}

}
