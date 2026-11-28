package dev.anshi.plan;

import java.util.List;

/** spec 非法（解析或静态校验失败）→ 服务层翻译成 API 错误码 2101（带字段级 errors）。 */
public class InvalidSpecException extends RuntimeException {

    private final List<SpecError> errors;

    public InvalidSpecException(List<SpecError> errors) {
        super("给药方案校验失败: " + errors);
        this.errors = List.copyOf(errors);
    }

    public List<SpecError> getErrors() {
        return errors;
    }
}
