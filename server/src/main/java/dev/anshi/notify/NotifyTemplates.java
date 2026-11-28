package dev.anshi.notify;

import java.util.Map;

/** 模板文案（规则模板，非 LLM 生成——I-1）。payload 只做上下文补充。 */
public final class NotifyTemplates {

    private static final Map<String, String> TEXTS = Map.of(
            "DOSE_REMIND", "到点啦，记得吃药",
            "DOSE_REMIND_AGAIN", "还没确认服用哦，再提醒一次",
            "DOSE_ESCALATED", "服药超时未确认，家人请关注",
            "DOSE_CONSULT_DOCTOR", "是否补服请咨询医生，勿自行决定",
            "DOSE_MISSED", "已记为漏服，请注意观察老人状态",
            "DOSE_SKIPPED", "长辈主动跳过了本次服药");

    private NotifyTemplates() {
    }

    public static String text(String templateCode) {
        return TEXTS.getOrDefault(templateCode, templateCode);
    }
}
