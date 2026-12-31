package pl.szczurradar.api.config;

import java.util.Locale;

import com.fasterxml.jackson.annotation.JsonValue;
import org.springframework.http.HttpStatus;

/**
 * Every application error the API answers with, and its HTTP status. On the wire it is the
 * lower-case name in {@code {"detail": "<code>"}} — part of the contract with the SPA
 * ({@code szczur-radar-web/src/api/client.ts}), so renaming a constant changes the API. The list of codes is
 * copied into {@code szczur-radar-web/src/contract/rules.json}, which {@code SpaRulesTest} (here) and
 * {@code rules.test.ts} (the SPA) compare with the code and the SPA.
 */
public enum ErrorCode {

	/**
	 * Unknown e-mail, wrong password, an account without a password or one that cannot log in (a
	 * system account) — indistinguishable.
	 */
	INVALID_CREDENTIALS(HttpStatus.UNAUTHORIZED),

	/**
	 * No valid session, or the session's account no longer exists; on {@code /internal/**} no valid
	 * trigger token.
	 */
	NOT_AUTHENTICATED(HttpStatus.UNAUTHORIZED),

	/** Logged in but lacking the role. */
	FORBIDDEN(HttpStatus.FORBIDDEN),

	/** Login limiter refused the attempt (sent with {@code Retry-After}). */
	TOO_MANY_ATTEMPTS(HttpStatus.TOO_MANY_REQUESTS),

	/** State-changing request from a foreign {@code Origin}. */
	CROSS_ORIGIN(HttpStatus.FORBIDDEN),

	/** Malformed JSON, unknown fields, wrong types or failed validation. */
	INVALID_REQUEST(HttpStatus.BAD_REQUEST),

	/** A body in a format other than JSON. */
	UNSUPPORTED_MEDIA_TYPE(HttpStatus.UNSUPPORTED_MEDIA_TYPE),

	/** An activation link that is unknown, used, expired or replaced by a newer one (indistinguishable). */
	ACTIVATION_LINK_INVALID(HttpStatus.BAD_REQUEST),

	/** A new password outside the policy: 12–128 characters (code points, {@code auth/Passwords}). */
	PASSWORD_POLICY(HttpStatus.BAD_REQUEST),

	/** A pipeline run is already queued or running; the request created nothing. */
	PIPELINE_BUSY(HttpStatus.CONFLICT),

	/** An unread notification cannot be dismissed; read it first. */
	NOTIFICATION_UNREAD(HttpStatus.CONFLICT),

	/**
	 * A posts run named a dead post (3 failed attempts); a dead post comes back through
	 * {@code POST /api/admin/posts/restore} (S-33).
	 */
	POST_DEAD(HttpStatus.BAD_REQUEST),

	/** No assessed post has this id (an unknown id, or a stage other than {@code assessed}). */
	POST_NOT_FOUND(HttpStatus.NOT_FOUND),

	/** A range run needs a source that is not configured here (e.g. no keys), or no source is. */
	SOURCE_NOT_CONFIGURED(HttpStatus.SERVICE_UNAVAILABLE),

	/**
	 * The addressed resource (e.g. a pipeline run by its id) does not exist; a notification also when it is
	 * another admin's.
	 */
	NOT_FOUND(HttpStatus.NOT_FOUND),

	/**
	 * An unexpected server error: an uncaught exception, or any 5xx the container reports. Details only in
	 * the log, never in the body.
	 */
	INTERNAL_ERROR(HttpStatus.INTERNAL_SERVER_ERROR);

	private final HttpStatus status;

	ErrorCode(HttpStatus status) {
		this.status = status;
	}

	public HttpStatus status() {
		return status;
	}

	/**
	 * The error {@code /error} answers with for a status the container reports (an unhandled exception, an
	 * unknown route, a method the route does not allow): 400, 401, 403, 404 and 415 keep their own codes,
	 * every 5xx is {@link #INTERNAL_ERROR}, any other status is {@link #INVALID_REQUEST}.
	 */
	public static ErrorCode forStatus(int status) {
		if (status >= 500) {
			return INTERNAL_ERROR;
		}
		return switch (status) {
			case 401 -> NOT_AUTHENTICATED;
			case 403 -> FORBIDDEN;
			case 404 -> NOT_FOUND;
			case 415 -> UNSUPPORTED_MEDIA_TYPE;
			default -> INVALID_REQUEST;
		};
	}

	/** The value of {@code detail}, e.g. {@code invalid_credentials}. */
	@JsonValue
	public String code() {
		return name().toLowerCase(Locale.ROOT);
	}

}
