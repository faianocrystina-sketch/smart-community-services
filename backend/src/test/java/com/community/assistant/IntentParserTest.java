package com.community.assistant;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

import java.time.LocalDate;
import java.util.Map;

class IntentParserTest {
    @Test
    void relativeWeekdaysAreGroundedToShanghaiCalendar() {
        LocalDate sunday = LocalDate.of(2026, 9, 6);
        var result = IntentParser.infer("下周六下午3点到4点，12人预约活动室", Map.of(), sunday);
        assertThat(result)
                .containsEntry("date", "2026-09-12")
                .containsEntry("people", 12)
                .containsEntry("startTime", "15:00")
                .containsEntry("endTime", "16:00");
    }

    @Test
    void followupKeepsPriorDateAndChangesPeople() {
        var result =
                IntentParser.infer(
                        "改成15人",
                        Map.of("intent", "RESERVATION", "date", "2026-09-12", "people", 12),
                        LocalDate.of(2026, 9, 6));
        assertThat(result)
                .containsEntry("intent", "RESERVATION")
                .containsEntry("people", 15)
                .containsEntry("date", "2026-09-12");
    }

    @Test
    void howToQuestionsDoNotStartBusinessDrafts() {
        assertThat(IntentParser.infer("如何提交报修？", Map.of(), LocalDate.of(2026, 9, 6)))
                .containsEntry("intent", "KNOWLEDGE");
    }

    @Test
    void explicitLocationIsKeptForRepairFollowup() {
        var result =
                IntentParser.infer(
                        "位置：1号楼101室厨房",
                        Map.of("intent", "REPAIR", "description", "水管持续漏水"),
                        LocalDate.of(2026, 9, 6));
        assertThat(result)
                .containsEntry("description", "水管持续漏水")
                .containsEntry("location", "1号楼101室厨房");
    }

    @Test
    void explicitPastWeekAndInvalidTimesStayVisibleForValidation() {
        assertThat(IntentParser.infer("本周一25:99预约活动室", Map.of(), LocalDate.of(2026, 9, 6)))
                .containsEntry("date", "2026-08-31")
                .containsEntry("startTime", "25:99");
        assertThat(
                        IntentParser.infer(
                                "改为2026-02-31",
                                Map.of("intent", "RESERVATION", "date", "2026-09-07"),
                                LocalDate.of(2026, 9, 6)))
                .containsEntry("date", "2026-02-31");
    }
}
