package com.sentinelops.ai;

public class AiProviderException extends RuntimeException {
    private final boolean retryable;
    public AiProviderException(String code, boolean retryable) { super(code); this.retryable = retryable; }
    public AiProviderException(String code, boolean retryable, Throwable cause) { super(code, cause); this.retryable = retryable; }
    public boolean retryable() { return retryable; }
}
