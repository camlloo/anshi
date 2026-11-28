package dev.anshi.common;

import java.util.Map;

/**
 * 业务异常：携带 {@link ErrorCode}（决定业务 code 与 HTTP 状态），可附额外数据
 * （如 2103 命中禁忌规则时带回 warnings）。
 */
public class BizException extends RuntimeException {

    private final ErrorCode errorCode;
    private final transient Map<String, Object> extra;

    public BizException(ErrorCode errorCode) {
        this(errorCode, errorCode.getMsg(), null);
    }

    public BizException(ErrorCode errorCode, String msg) {
        this(errorCode, msg, null);
    }

    public BizException(ErrorCode errorCode, Map<String, Object> extra) {
        this(errorCode, errorCode.getMsg(), extra);
    }

    private BizException(ErrorCode errorCode, String msg, Map<String, Object> extra) {
        super(msg);
        this.errorCode = errorCode;
        this.extra = extra;
    }

    public ErrorCode getErrorCode() {
        return errorCode;
    }

    public int getHttpStatus() {
        return errorCode.getHttpStatus();
    }

    public Map<String, Object> getExtra() {
        return extra;
    }
}
