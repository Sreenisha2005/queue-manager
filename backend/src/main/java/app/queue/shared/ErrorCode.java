package app.queue.shared;

/** Why a command was refused. Screens react to the code; the HTTP status goes with it. */
public enum ErrorCode {

	SLOT_TAKEN(409),
	INVALID_START(422),
	TOO_SOON(422),
	TOO_FAR(422),
	OUTSIDE_HOURS(422),
	STAFF_NOT_QUALIFIED(422),
	KEY_REUSED(422),
	INVALID_INPUT(400),
	NOT_FOUND(404),
	SIGN_IN_FAILED(401),
	NOT_SIGNED_IN(401),
	FORBIDDEN(403),
	RATE_LIMITED(429),
	TRY_AGAIN(503),
	INTERNAL(500);

	private final int httpStatus;

	ErrorCode(int httpStatus) {
		this.httpStatus = httpStatus;
	}

	public int httpStatus() {
		return httpStatus;
	}
}
