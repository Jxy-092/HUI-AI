package dev.javaagent.common;

public final class ApiException extends RuntimeException {
    private static final long serialVersionUID = 1L;
    public final int status;

    public ApiException(int status, String message) {
        super(message);
        this.status = status;
    }
}
