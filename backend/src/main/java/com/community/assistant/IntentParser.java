package com.community.assistant;

import java.time.*;
import java.time.temporal.TemporalAdjusters;
import java.util.*;
import java.util.regex.*;

/**
 * Deterministic date grounding and explicit fallback; it is labelled RULES, never presented as a
 * model response.
 */
public final class IntentParser {
    private IntentParser() {}

    public static Map<String, Object> infer(
            String message, Map<String, Object> previous, LocalDate today) {
        Map<String, Object> context = new LinkedHashMap<>(previous);
        String intent = String.valueOf(previous.getOrDefault("intent", "KNOWLEDGE"));
        if (message.matches("(?s).*(如何|怎么|哪里|规定|政策|指南).*")) intent = "KNOWLEDGE";
        else if (message.matches("(?s).*(异议|收费有误|账单有误|费用不对).*")) intent = "DISPUTE";
        else if (message.matches("(?s).*(账单|物业费|费用|缴费).*")) intent = "BILL";
        else if (message.matches("(?s).*(进度|我的报修|我的工单).*")) intent = "MY_REPAIRS";
        else if (message.matches("(?s).*(预约|场地|活动室|运动场|羽毛球|容纳|生日会).*")) intent = "RESERVATION";
        else if (message.matches("(?s).*(报修|漏水|积水|垃圾|路灯|灯坏|破损|水管|电梯|故障).*")) intent = "REPAIR";
        if (!intent.equals(previous.get("intent"))) context.clear();
        context.put("intent", intent);
        Matcher people = Pattern.compile("(?<![0-9])([0-9]{1,4})\\s*(人|位)").matcher(message);
        if (people.find()) context.put("people", Integer.parseInt(people.group(1)));
        Matcher exact = Pattern.compile("(20[0-9]{2}-[0-9]{2}-[0-9]{2})").matcher(message);
        if (exact.find()) {
            try {
                context.put("date", LocalDate.parse(exact.group(1)).toString());
            } catch (DateTimeException ignored) {
                context.put("date", exact.group(1));
            }
        } else if (message.contains("后天")) context.put("date", today.plusDays(2).toString());
        else if (message.contains("明天")) context.put("date", today.plusDays(1).toString());
        else if (message.contains("今天")) context.put("date", today.toString());
        else {
            Matcher weekday = Pattern.compile("(下周|本周|这周|周|星期)([一二三四五六日天])").matcher(message);
            if (weekday.find()) {
                int day = "一二三四五六日".indexOf(weekday.group(2)) + 1;
                if (day == 0) day = 7;
                LocalDate monday = today.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY));
                LocalDate date =
                        switch (weekday.group(1)) {
                            case "下周" -> monday.plusWeeks(1).plusDays(day - 1);
                            case "本周", "这周" -> monday.plusDays(day - 1);
                            default -> today.with(TemporalAdjusters.nextOrSame(DayOfWeek.of(day)));
                        };
                context.put("date", date.toString());
            }
        }
        Matcher hour =
                Pattern.compile("(上午|下午|晚上)?\\s*([0-9]{1,2})(?:点|:([0-9]{2}))").matcher(message);
        if (hour.find()) {
            int h = Integer.parseInt(hour.group(2)),
                    m = hour.group(3) == null ? 0 : Integer.parseInt(hour.group(3));
            if (("下午".equals(hour.group(1)) || "晚上".equals(hour.group(1))) && h < 12) h += 12;
            if (h < 24 && m < 60) {
                context.put("startTime", String.format("%02d:%02d", h, m));
                boolean afternoon = h >= 12;
                if (hour.find()) {
                    int ending = Integer.parseInt(hour.group(2)),
                            minutes = hour.group(3) == null ? 0 : Integer.parseInt(hour.group(3));
                    if (("下午".equals(hour.group(1))
                                    || "晚上".equals(hour.group(1))
                                    || hour.group(1) == null && afternoon)
                            && ending < 12) ending += 12;
                    context.put("endTime", String.format("%02d:%02d", ending, minutes));
                }
            } else context.put("startTime", String.format("%02d:%02d", h, m));
        } else if (message.contains("下午")) context.put("startTime", "12:00");
        else if (message.contains("上午")) context.put("startTime", "08:00");
        Matcher location =
                Pattern.compile("([0-9一二三四五六七八九十]+\\s*号?楼[^，。；\n]{0,45})").matcher(message);
        if (location.find()) context.put("location", location.group(1));
        if (message.startsWith("位置") || message.startsWith("地点"))
            context.put("location", message.replaceFirst("^(位置|地点)[:：]?\\s*", ""));
        if (intent.equals("REPAIR") && !context.containsKey("description")) {
            context.put("description", message);
            context.put("title", message.substring(0, Math.min(message.length(), 60)));
        }
        if (intent.equals("DISPUTE")) context.put("content", message);
        for (String resource : List.of("活动室", "羽毛球", "运动场", "篮球", "会议室"))
            if (message.contains(resource)) {
                context.put("keyword", resource);
                break;
            }
        return context;
    }
}
