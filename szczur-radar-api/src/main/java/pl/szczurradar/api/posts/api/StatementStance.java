package pl.szczurradar.api.posts.api;

import pl.szczurradar.api.agents.assessor.contract.Direction;

/**
 * An author's stance on a target of a statement ({@link TargetStatement}): the direction, and whether it is hedged
 * ("(ostrożnie)").
 */
record StatementStance(Direction direction, boolean hedged) {
}
