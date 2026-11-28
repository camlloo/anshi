package dev.anshi.common;

import lombok.Getter;

/**
 * 错误码表（与 docs/API.md §错误码 对齐）：10xx 通用，2xxx 业务语义（各里程碑启用）。
 * httpStatus 决定 HTTP 状态码，code 是前端/测试认的业务码。
 */
@Getter
public enum ErrorCode {

    SERVER_ERROR(1000, 500, "服务器开小差了，请稍后重试"),
    PARAM_INVALID(1001, 400, "参数不合法"),
    UNAUTHORIZED(1002, 401, "未登录或令牌已失效"),
    FORBIDDEN(1003, 403, "无权访问"),
    NOT_FOUND(1004, 404, "资源不存在"),
    METHOD_NOT_ALLOWED(1005, 405, "请求方法不支持"),
    USERNAME_TAKEN(1101, 400, "用户名已被占用"),
    LOGIN_FAILED(1102, 400, "用户名或密码错误"),

    // ---- 给药方案 spec（M1 起使用）----
    PLAN_SPEC_INVALID(2101, 400, "给药方案校验失败"),
    PLAN_DRY_RUN_EMPTY(2102, 400, "该方案未来 14 天内一颗药都不会生成，请检查频次与疗程"),
    PLAN_WARNING_NEED_CONFIRM(2103, 400, "存在配伍警示，需要二次确认"),

    // ---- dose 状态机（M2 起使用）----
    DOSE_ILLEGAL_TRANSITION(2201, 403, "服药单当前状态不允许该操作"),
    ELDER_TOKEN_CROSS_PROFILE(2202, 403, "长辈令牌只能访问自己的档案"),

    // ---- 拍照建档 intake（M3 起使用）----
    INTAKE_PARSE_FAILED(2301, 400, "照片解析失败，请手动录入"),
    INTAKE_SCHEMA_INVALID(2302, 400, "解析结果校验未通过，请手动录入");

    private final int code;
    private final int httpStatus;
    private final String msg;

    ErrorCode(int code, int httpStatus, String msg) {
        this.code = code;
        this.httpStatus = httpStatus;
        this.msg = msg;
    }
}
