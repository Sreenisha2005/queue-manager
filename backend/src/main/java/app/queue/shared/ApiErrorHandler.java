package app.queue.shared;

import java.util.Map;
import java.util.TreeMap;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.MediaType;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.validation.FieldError;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.context.request.WebRequest;
import org.springframework.web.servlet.mvc.method.annotation.ResponseEntityExceptionHandler;

/**
 * Turns every error the API returns into {@code application/problem+json} with a {@code code}
 * the screens can react to.
 *
 * <ul>
 * <li>A {@link BusinessException} keeps its code, status and (safe) message.
 * <li>Validation failures are {@code INVALID_INPUT}, with a {@code fields} map of field to
 * problem. The rejected values are never echoed back: they may be personal data.
 * <li>Anything unexpected is a plain 500 with code {@code INTERNAL} and no internal detail. The
 * exception is logged on the server only.
 * </ul>
 */
@RestControllerAdvice
public class ApiErrorHandler extends ResponseEntityExceptionHandler {

	private static final Logger log = LoggerFactory.getLogger(ApiErrorHandler.class);

	/** A problem response for a code, with the code's own status. Also used by the security layer. */
	public static ProblemDetail problem(ErrorCode code, String detail) {
		ProblemDetail problem = ProblemDetail.forStatusAndDetail(HttpStatus.valueOf(code.httpStatus()), detail);
		problem.setProperty("code", code.name());
		return problem;
	}

	@ExceptionHandler(BusinessException.class)
	ResponseEntity<ProblemDetail> business(BusinessException e) {
		return respond(problem(e.code(), e.getMessage()));
	}

	@ExceptionHandler(Exception.class)
	ResponseEntity<ProblemDetail> unexpected(Exception e) {
		log.error("Unexpected error", e);
		return respond(problem(ErrorCode.INTERNAL, "Something went wrong on our side."));
	}

	@Override
	protected @Nullable ResponseEntity<Object> handleMethodArgumentNotValid(MethodArgumentNotValidException e,
			HttpHeaders headers, HttpStatusCode status, WebRequest request) {
		Map<String, String> fields = new TreeMap<>();
		for (FieldError error : e.getBindingResult().getFieldErrors()) {
			fields.putIfAbsent(error.getField(), error.getDefaultMessage());
		}
		ProblemDetail problem = problem(ErrorCode.INVALID_INPUT, "Some details are missing or not valid.");
		problem.setProperty("fields", fields);
		return handleExceptionInternal(e, problem, headers, status, request);
	}

	/** Spring's own errors (unreadable body, unknown path, wrong method): add a code, keep the status. */
	@Override
	protected ResponseEntity<Object> createResponseEntity(@Nullable Object body, HttpHeaders headers,
			HttpStatusCode status, WebRequest request) {
		if (body instanceof ProblemDetail problem
				&& (problem.getProperties() == null || !problem.getProperties().containsKey("code"))) {
			ErrorCode code = status.value() == 404 ? ErrorCode.NOT_FOUND
					: status.is4xxClientError() ? ErrorCode.INVALID_INPUT : ErrorCode.INTERNAL;
			problem.setProperty("code", code.name());
		}
		HttpHeaders problemHeaders = new HttpHeaders();
		problemHeaders.putAll(headers);
		problemHeaders.setContentType(MediaType.APPLICATION_PROBLEM_JSON);
		return new ResponseEntity<>(body, problemHeaders, status);
	}

	private static ResponseEntity<ProblemDetail> respond(ProblemDetail problem) {
		return ResponseEntity.status(problem.getStatus())
			.contentType(MediaType.APPLICATION_PROBLEM_JSON)
			.body(problem);
	}
}
