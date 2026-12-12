package pl.szczurradar.api.posts;

import java.time.Instant;
import java.util.UUID;

import org.jspecify.annotations.Nullable;

import pl.szczurradar.api.agents.assessor.contract.ItemType;
import pl.szczurradar.api.sources.Source;

/**
 * What a target's card shows of a post ({@link PostRepository#findCardPosts}): where it came from, when, its title
 * and its author, not its text.
 *
 * @param channel the source's channel in the source's own spelling, without a prefix
 * @param title {@code null} for a post without one (a Wykop entry)
 * @param author {@code null} when the source gave none
 */
public record CardPost(UUID id, Source source, String channel, ItemType itemType, Instant publishedAt,
		@Nullable String title, @Nullable String author) {
}
