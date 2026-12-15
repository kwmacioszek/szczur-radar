package pl.szczurradar.api.posts;

import java.time.Instant;
import java.util.UUID;

import pl.szczurradar.api.agents.assessor.contract.Direction;
import pl.szczurradar.api.agents.assessor.contract.TargetKind;

/**
 * One target of a post's latest {@code ok} assessment, as the catalogue of targets and a target's card read it
 * ({@link PostRepository#findTargetStances}).
 *
 * @param postId the post
 * @param ordinal the target's position in the assessment's {@code targets}, from 1 ({@code post_targets.ordinal})
 * @param publishedAt the post's {@code published_at} (the copy in {@code post_targets})
 * @param quote the target's anchor text ({@code target.anchor.quote}) as the model quoted it
 * @param key the target's key ({@code post_targets.target_key}): the anchor text normalized by the rule of
 *     {@code text/AnchorText.normalize} in the database (its copy {@code target_key()}, V19); empty for an anchor of
 *     {@code #} alone
 * @param kind the target's kind
 * @param direction the direction of the author's stance on it ({@code target.stance.direction})
 */
public record TargetStance(UUID postId, int ordinal, Instant publishedAt, String quote, String key,
		TargetKind kind, Direction direction) {
}
