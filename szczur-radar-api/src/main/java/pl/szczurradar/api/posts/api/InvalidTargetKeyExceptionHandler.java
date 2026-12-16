package pl.szczurradar.api.posts.api;

import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

import pl.szczurradar.api.config.ApiError;
import pl.szczurradar.api.config.ErrorCode;

/**
 * The one answer to a target's key a request cannot have ({@link InvalidTargetKeyException}), for every route of a
 * key: a target's card's {@code key} and the feed's {@code target} — a 400 {@code invalid_request}.
 */
@RestControllerAdvice(assignableTypes = { PostController.class, TargetController.class })
class InvalidTargetKeyExceptionHandler {

	@ExceptionHandler(InvalidTargetKeyException.class)
	ResponseEntity<ApiError> invalidKey() {
		return ApiError.response(ErrorCode.INVALID_REQUEST);
	}

}
