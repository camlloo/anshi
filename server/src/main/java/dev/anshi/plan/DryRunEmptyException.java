package dev.anshi.plan;

/** dry-run 展开 14 天结果为空 → API 错误码 2102（"这个方案一颗药都不会生成"是用户配错的黄金信号）。 */
public class DryRunEmptyException extends RuntimeException {

    public DryRunEmptyException() {
        super("该方案未来 14 天内一颗药都不会生成，请检查频次与疗程");
    }
}
