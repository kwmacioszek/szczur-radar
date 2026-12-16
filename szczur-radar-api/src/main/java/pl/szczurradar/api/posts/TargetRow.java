package pl.szczurradar.api.posts;

import pl.szczurradar.api.agents.assessor.contract.TargetKind;

/**
 * One target of the catalogue (FR-037, FR-038): the targets of a period grouped by their normalized anchor text
 * ({@link TargetTally}). Every post counts once in {@code posts} and once in exactly one of the three stances, so
 * {@code posts = bullish + bearish + other}.
 *
 * @param key the anchor text normalized as FR-011a compares anchors, {@code post_targets.target_key}: computed by the
 *     rule of {@code text/AnchorText.normalize} in the database ({@code target_key()}, V19); lower case, without a
 *     leading {@code #}; the target's identity
 * @param name the most frequent form of the anchor text among the key's targets, white space stripped at both
 *     ends; on a tie the first by {@link String#compareTo}
 * @param kind the most frequent kind among the key's targets; on a tie the first in {@link TargetKind}'s order
 * @param posts the posts with a target of the key
 * @param bullish the posts whose stance on the key is {@code bullish}
 * @param bearish the posts whose stance on the key is {@code bearish}
 * @param other the posts with any other stance on the key ({@code neutral}, {@code mixed}, {@code unclear},
 *     {@code not_expressed}), or with targets of the key in different stances
 */
public record TargetRow(String key, String name, TargetKind kind, long posts, long bullish, long bearish,
		long other) {
}
