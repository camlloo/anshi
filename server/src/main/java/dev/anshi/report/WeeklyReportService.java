package dev.anshi.report;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import dev.anshi.persistence.mapper.DoseRecordMapper;
import dev.anshi.persistence.po.DoseRecordPO;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

/**
 * 周报（M4 验收：指标对着手算样例核验）。
 * 统计口径：窗口内状态 ∈ {TAKEN, SKIPPED, MISSED} 的 dose 为"已结算"；
 * adherence = TAKEN / 已结算；窗口内无已结算 dose → adherence = null（前端显示 "--"）。
 * 漏服矩阵：7(周一..周日) × 4 时段（早餐 5-10 点 / 午餐 10-15 / 晚餐 15-20 / 睡前夜 20-5），计 MISSED 数。
 * insights 为规则模板文案，非 LLM（I-1）。
 */
@Service
@RequiredArgsConstructor
public class WeeklyReportService {

    private static final String[] SLOT_LABELS = {"早餐", "午餐", "晚餐", "睡前"};

    private final DoseRecordMapper doseRecordMapper;

    public record Trend(Double thisWeek, Double lastWeek, Double delta) {
    }

    public record WeeklyReport(Double adherence, int[][] missedBySlot, Trend trendVsLastWeek,
                               List<String> insights, LocalDate weekStart) {
    }

    public WeeklyReport weekly(Long elderId, LocalDate weekRef) {
        LocalDate weekStart = weekRef.with(DayOfWeek.MONDAY);
        Stats thisWeek = stats(elderId, weekStart, weekStart.plusDays(7));
        Stats lastWeek = stats(elderId, weekStart.minusDays(7), weekStart);

        Double adherence = thisWeek.decided == 0 ? null
                : thisWeek.taken / (double) thisWeek.decided;
        Double lastAdherence = lastWeek.decided == 0 ? null
                : lastWeek.taken / (double) lastWeek.decided;
        Double delta = (adherence != null && lastAdherence != null) ? adherence - lastAdherence : null;

        List<String> insights = buildInsights(adherence, thisWeek, delta);

        return new WeeklyReport(adherence, thisWeek.missedBySlot,
                new Trend(adherence, lastAdherence, delta), insights, weekStart);
    }

    private Stats stats(Long elderId, LocalDate from, LocalDate to) {
        List<DoseRecordPO> rows = doseRecordMapper.selectList(new LambdaQueryWrapper<DoseRecordPO>()
                .eq(DoseRecordPO::getElderId, elderId)
                .ge(DoseRecordPO::getPlannedAt, from.atStartOfDay())
                .lt(DoseRecordPO::getPlannedAt, to.atStartOfDay()));
        Stats stats = new Stats();
        stats.missedBySlot = new int[7][4];
        for (DoseRecordPO row : rows) {
            int dayIndex = row.getPlannedAt().getDayOfWeek().getValue() - 1; // ISO 周一=1 → 0..6
            switch (row.getStatus()) {
                case "TAKEN" -> stats.taken++;
                case "SKIPPED" -> stats.skipped++;
                case "MISSED" -> {
                    stats.missed++;
                    stats.missedBySlot[dayIndex][slotOf(row.getPlannedAt())]++;
                }
                default -> { /* PENDING/CANCELLED 不计入依从率 */ }
            }
        }
        stats.decided = stats.taken + stats.skipped + stats.missed;
        return stats;
    }

    /** 时段映射：5-10 早餐 / 10-15 午餐 / 15-20 晚餐 / 其余睡前。 */
    static int slotOf(LocalDateTime plannedAt) {
        int h = plannedAt.getHour();
        if (h >= 5 && h < 10) {
            return 0;
        }
        if (h >= 10 && h < 15) {
            return 1;
        }
        if (h >= 15 && h < 20) {
            return 2;
        }
        return 3;
    }

    static String slotLabel(int slot) {
        return SLOT_LABELS[slot];
    }

    private List<String> buildInsights(Double adherence, Stats stats, Double delta) {
        List<String> insights = new ArrayList<>();
        if (stats.decided == 0) {
            insights.add("本周暂无服药记录");
            return insights;
        }
        if (adherence != null && adherence >= 0.9) {
            insights.add("本周按时服药情况很好，继续保持");
        }
        if (stats.missed >= 3) {
            int worstSlot = worstSlot(stats.missedBySlot);
            insights.add("本周漏服 %d 次，主要集中在「%s」时段，建议多加关注"
                    .formatted(stats.missed, slotLabel(worstSlot)));
        } else if (stats.missed >= 1 && (adherence == null || adherence < 0.9)) {
            insights.add("本周漏服 %d 次，请留意".formatted(stats.missed));
        }
        if (stats.skipped >= 1) {
            insights.add("本周主动跳过 %d 次，请留意长辈身体状况".formatted(stats.skipped));
        }
        if (delta != null && delta <= -0.15) {
            insights.add("依从率比上周下降 %d%%，建议家人多关心".formatted(Math.round(-delta * 100)));
        }
        return insights;
    }

    private static int worstSlot(int[][] matrix) {
        int best = 0;
        int bestVal = -1;
        for (int day = 0; day < 7; day++) {
            for (int slot = 0; slot < 4; slot++) {
                if (matrix[day][slot] > bestVal) {
                    bestVal = matrix[day][slot];
                    best = slot;
                }
            }
        }
        return best;
    }

    private static class Stats {
        int taken;
        int skipped;
        int missed;
        int decided;
        int[][] missedBySlot;
    }
}
