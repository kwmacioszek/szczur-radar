package pl.szczurradar.api.posts.api;

import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

import pl.szczurradar.api.config.ApiError;
import pl.szczurradar.api.config.ErrorCode;

/**
 * The one answer to a day of publication a request cannot have ({@link InvalidDayException}), for every route of days:
 * the feed's {@code from} and {@code to}, the {@code day} of the catalogue, a target's card and the day's overview —
 * a 400 {@code invalid_request}.
 */
@RestControllerAdvice(assignableTypes = { PostController.class, TargetController.class, OverviewController.class })
class InvalidDayExceptionHandler {

	@ExceptionHandler(InvalidDayException.class)
	ResponseEntity<ApiError> invalidDay() {
		return ApiError.response(ErrorCode.INVALID_REQUEST);
	}

}
