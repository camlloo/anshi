package dev.anshi.common;

import dev.anshi.plan.DryRunEmptyException;
import dev.anshi.plan.InvalidSpecException;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.web.HttpRequestMethodNotSupportedException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.servlet.resource.NoResourceFoundException;

import java.util.Map;

/**
 * 全局异常 → 统一 Result 结构。安全层的 401/403 由 SecurityConfig 的
 * entry point / denied handler 输出，这里兜 MVC 层。
 */
@Slf4j
@RestControllerAdvice
public class GlobalExceptionHandler {

    @ExceptionHandler(BizException.class)
    public ResponseEntity<Result<Object>> handleBiz(BizException e) {
        return ResponseEntity.status(e.getHttpStatus())
                .body(new Result<>(e.getErrorCode().getCode(), e.getMessage(), e.getExtra()));
    }

    @ExceptionHandler(MethodArgumentNotValidException.class)
    public ResponseEntity<Result<Void>> handleInvalid(MethodArgumentNotValidException e) {
        String detail = e.getBindingResult().getFieldErrors().stream()
                .map(f -> f.getField() + ": " + f.getDefaultMessage())
                .findFirst()
                .orElse(ErrorCode.PARAM_INVALID.getMsg());
        return badRequest(detail);
    }

    @ExceptionHandler(HttpMessageNotReadableException.class)
    public ResponseEntity<Result<Void>> handleUnreadable(HttpMessageNotReadableException e) {
        return badRequest("请求体缺失或格式错误");
    }

    @ExceptionHandler(AccessDeniedException.class)
    public ResponseEntity<Result<Void>> handleDenied(AccessDeniedException e) {
        return ResponseEntity.status(ErrorCode.FORBIDDEN.getHttpStatus())
                .body(new Result<>(ErrorCode.FORBIDDEN.getCode(), ErrorCode.FORBIDDEN.getMsg(), null));
    }

    /** 框架层的 404/405 不能被下面的兜底吞成 500，保留正确语义。 */
    @ExceptionHandler(NoResourceFoundException.class)
    public ResponseEntity<Result<Void>> handleNoResource(NoResourceFoundException e) {
        return status(ErrorCode.NOT_FOUND);
    }

    @ExceptionHandler(HttpRequestMethodNotSupportedException.class)
    public ResponseEntity<Result<Void>> handleMethodNotSupported(HttpRequestMethodNotSupportedException e) {
        return status(ErrorCode.METHOD_NOT_ALLOWED);
    }

    /** plan 域异常 → API 错误码翻译（2101 带字段级 errors / 2102 空展开）。 */
    @ExceptionHandler(InvalidSpecException.class)
    public ResponseEntity<Result<Object>> handleInvalidSpec(InvalidSpecException e) {
        return ResponseEntity.status(ErrorCode.PLAN_SPEC_INVALID.getHttpStatus())
                .body(new Result<>(ErrorCode.PLAN_SPEC_INVALID.getCode(), e.getMessage(),
                        Map.of("errors", e.getErrors())));
    }

    @ExceptionHandler(DryRunEmptyException.class)
    public ResponseEntity<Result<Void>> handleDryRunEmpty(DryRunEmptyException e) {
        return ResponseEntity.status(ErrorCode.PLAN_DRY_RUN_EMPTY.getHttpStatus())
                .body(new Result<>(ErrorCode.PLAN_DRY_RUN_EMPTY.getCode(), e.getMessage(), null));
    }

    @ExceptionHandler(Exception.class)
    public ResponseEntity<Result<Void>> handleOther(Exception e) {
        log.error("unhandled exception", e);
        return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR)
                .body(new Result<>(ErrorCode.SERVER_ERROR.getCode(), ErrorCode.SERVER_ERROR.getMsg(), null));
    }

    private ResponseEntity<Result<Void>> badRequest(String detail) {
        return ResponseEntity.status(ErrorCode.PARAM_INVALID.getHttpStatus())
                .body(new Result<>(ErrorCode.PARAM_INVALID.getCode(), detail, null));
    }

    private ResponseEntity<Result<Void>> status(ErrorCode errorCode) {
        return ResponseEntity.status(errorCode.getHttpStatus())
                .body(new Result<>(errorCode.getCode(), errorCode.getMsg(), null));
    }
}
