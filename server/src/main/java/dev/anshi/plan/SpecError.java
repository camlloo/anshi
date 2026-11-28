package dev.anshi.plan;

import java.util.List;

/** 字段级校验错误：field 是 spec 内的 JSON 路径（如 times[0].offset_min），2101 返回给前端。 */
public record SpecError(String field, String message) {
}
