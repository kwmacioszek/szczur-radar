package pl.szczurradar.api.posts.api;

import pl.szczurradar.api.posts.TargetCatalog;
import pl.szczurradar.api.text.AnchorText;

/**
 * The one rule of a target's key in a request parameter: a card's {@code key} (S-58, {@code GET /api/targets/card})
 * and the feed's {@code target} ({@code GET /api/posts}). The parameter is at most
 * {@value TargetCatalog#MAX_KEY_LENGTH} UTF-16 units before it is normalized as a key ({@link AnchorText#normalize}:
 * {@code #ORLEN} is {@code orlen}), and the key is not empty after it; anything else is a 400
 * {@code invalid_request} ({@link InvalidTargetKeyException}). The SPA's copy of the limit is
 * {@code targetKeyMaxLength} in {@code rules.json}. A NUL is not this rule's: the feed's parameter refuses it, as its
 * other texts, before the key reaches the database; a card's key never does.
 */
final class TargetKey {

	private TargetKey() {
	}

	/**
	 * {@code raw} normalized as a key.
	 *
	 * @throws InvalidTargetKeyException when {@code raw} is longer than {@value TargetCatalog#MAX_KEY_LENGTH} UTF-16
	 *     units or its key is empty
	 */
	static String parse(String raw) {
		if (raw.length() > TargetCatalog.MAX_KEY_LENGTH) {
			throw new InvalidTargetKeyException("target key too long");
		}
		String key = AnchorText.normalize(raw);
		if (key.isEmpty()) {
			throw new InvalidTargetKeyException("empty target key");
		}
		return key;
	}

}
