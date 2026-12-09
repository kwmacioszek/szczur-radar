package pl.szczurradar.api.posts;

import java.util.UUID;

import pl.szczurradar.api.agents.assessor.contract.Direction;
import pl.szczurradar.api.agents.assessor.contract.TargetKind;

/**
 * One target of a post's latest {@code ok} assessment, as the catalogue of targets reads it
 * ({@link PostRepository#findTargetStances}).
 *
 * @param postId the post
 * @param quote the target's anchor text ({@code target.anchor.quote}) as the model quoted it
 * @param kind the target's kind
 * @param direction the direction of the author's stance on it ({@code target.stance.direction})
 */
public record TargetStance(UUID postId, String quote, TargetKind kind, Direction direction) {
}
