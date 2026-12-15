package pl.szczurradar.api.posts.api;

/**
 * A day of publication a request cannot have ({@link PublicationDay}): a year outside 1–{@value PublicationDay#MAX_YEAR},
 * the feed's {@code from} after its {@code to}, or a {@code day} given together with a {@code period}. Every route of
 * days throws this one, and {@link InvalidDayExceptionHandler} answers it once: a 400 {@code invalid_request}.
 */
final class InvalidDayException extends RuntimeException {

	InvalidDayException(String message) {
		super(message);
	}

}
