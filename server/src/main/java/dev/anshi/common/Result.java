package dev.anshi.common;

/** 统一响应体 {code, msg, data}：code=0 成功，非 0 见 {@link ErrorCode}。 */
public record Result<T>(int code, String msg, T data) {

    public static Result<Void> ok() {
        return new Result<>(0, "ok", null);
    }

    public static <T> Result<T> ok(T data) {
        return new Result<>(0, "ok", data);
    }
}
