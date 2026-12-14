package pl.szczurradar.api.posts.api;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import org.jspecify.annotations.Nullable;

import pl.szczurradar.api.agents.assessor.contract.ItemType;
import pl.szczurradar.api.posts.CardPost;
import pl.szczurradar.api.posts.TargetCatalogCard;
import pl.szczurradar.api.sources.Source;

/**
 * A post naming a target, as a target's card (S-58, {@code TargetController}) and a card of the day's overview (S-59,
 * {@code OverviewController}) show it.
 *
 * @param channel the source's channel in the source's own spelling, without a prefix
 * @param title {@code null} for a post without one (a Wykop entry)
 * @param author {@code null} when the source gave none
 * @param stances the author's different stances on the target, in the order of the assessment's targets
 */
record TargetStatement(UUID postId, Source source, String channel, ItemType itemType, Instant publishedAt,
		@Nullable String title, @Nullable String author, List<StatementStance> stances) {

	static TargetStatement of(TargetCatalogCard.Statement statement) {
		CardPost post = statement.post();
		return new TargetStatement(post.id(), post.source(), post.channel(), post.itemType(), post.publishedAt(),
				post.title(), post.author(),
				statement.stances().stream().map(stance -> new StatementStance(stance.direction(), stance.hedged()))
					.toList());
	}

}
