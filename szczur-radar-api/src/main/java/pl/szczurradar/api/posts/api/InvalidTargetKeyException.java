package pl.szczurradar.api.posts.api;

/**
 * A target's key a request cannot have ({@link TargetKey}): longer than its limit, or empty once normalized. Every
 * route of a key throws this one, and {@link InvalidTargetKeyExceptionHandler} answers it once: a 400
 * {@code invalid_request}.
 */
final class InvalidTargetKeyException extends RuntimeException {

	InvalidTargetKeyException(String message) {
		super(message);
	}

}
