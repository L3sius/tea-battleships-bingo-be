package com.teaclan.battleships.api;

import java.util.Map;

import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

import com.teaclan.battleships.game.Rejected;

/** Every error is {@code {"error": "..."}} with a status that says whose fault it was. */
@RestControllerAdvice
public class ApiErrors {
	/** The caller's code was missing or wrong. */
	public static class Unauthorized extends RuntimeException {
		public Unauthorized(String message) {
			super(message);
		}
	}

	/** The thing asked for doesn't exist. */
	public static class NotFound extends RuntimeException {
		public NotFound(String message) {
			super(message);
		}
	}

	@ExceptionHandler(NotFound.class)
	public ResponseEntity<Map<String, String>> notFound(NotFound e) {
		return error(HttpStatus.NOT_FOUND, e.getMessage());
	}

	@ExceptionHandler(Unauthorized.class)
	public ResponseEntity<Map<String, String>> unauthorized(Unauthorized e) {
		return error(HttpStatus.UNAUTHORIZED, e.getMessage());
	}

	/** The request was understood but the rules refuse it right now. */
	@ExceptionHandler(Rejected.class)
	public ResponseEntity<Map<String, String>> rejected(Rejected e) {
		return error(HttpStatus.UNPROCESSABLE_CONTENT, e.getMessage());
	}

	@ExceptionHandler({IllegalArgumentException.class, HttpMessageNotReadableException.class})
	public ResponseEntity<Map<String, String>> badRequest(Exception e) {
		return error(HttpStatus.BAD_REQUEST, e.getMessage());
	}

	private static ResponseEntity<Map<String, String>> error(HttpStatus status, String message) {
		return ResponseEntity.status(status).body(Map.of("error", message == null ? status.getReasonPhrase() : message));
	}
}
