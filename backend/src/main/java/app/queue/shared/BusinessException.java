package app.queue.shared;

import java.util.Objects;

/** A command broke a business rule. The message is safe to show; it never carries personal data. */
public class BusinessException extends RuntimeException {

	private final ErrorCode code;

	public BusinessException(ErrorCode code, String message) {
		super(message);
		this.code = Objects.requireNonNull(code);
	}

	public ErrorCode code() {
		return code;
	}
}
