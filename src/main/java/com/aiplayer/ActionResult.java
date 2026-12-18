package com.aiplayer;

public record ActionResult(boolean done, boolean success, String message) {
	public static ActionResult running() {
		return new ActionResult(false, false, "");
	}

	public static ActionResult success(String message) {
		return new ActionResult(true, true, message);
	}

	public static ActionResult failure(String message) {
		return new ActionResult(true, false, message);
	}
}
