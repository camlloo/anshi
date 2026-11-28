package dev.anshi.medication.intake;

/**
 * 视觉解析提供者（I-1：LLM 只做草稿，引擎做判定，人做决定）。
 * recognize 返回原始文本（期望是 JSON）；解析/校验/修复回路在 IntakeService，Provider 不承担。
 */
public interface VisionProvider {

    /** @param repairHint 上一轮 schema 校验的错误提示（修复回路用），首轮为 null。 */
    String recognize(byte[] image, String repairHint);
}
