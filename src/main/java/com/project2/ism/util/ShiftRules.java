package com.project2.ism.util;

import java.time.DayOfWeek;
import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.format.DateTimeFormatter;
import java.time.format.TextStyle;
import java.util.Collection;
import java.util.EnumSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * Decides whether an employee may be logged in right now. No database, no clock: everything is passed in,
 * so every rule can be tested exactly.
 *
 * Rules
 *  - 24x7 shift: always allowed, except on a weekly off.
 *  - Normal shift: allowed from (start - grace) to (end + grace).
 *  - Overnight shift (end is before start, for example 22:00-06:00): the shift belongs to the day it STARTS on,
 *    so a Saturday night shift that runs into Sunday morning is a Saturday shift.
 *  - Weekly off: judged by the day the shift starts on.
 *  - A one-day override (granted by an admin) allows login in its time window and also on a weekly off.
 */
public final class ShiftRules {

    private static final DateTimeFormatter HHMM = DateTimeFormatter.ofPattern("HH:mm");

    private ShiftRules() {
    }

    public record ShiftSpec(String label, boolean alwaysOpen, LocalTime start, LocalTime end) {
    }

    /** from / to empty = the whole day. */
    public record DayOverride(LocalTime from, LocalTime to) {
    }

    /** windowEnd is the moment the session has to end (shift end + grace); null = no limit. */
    public record Decision(boolean allowed, String reason, LocalDateTime windowEnd) {
        static Decision allow(LocalDateTime windowEnd) {
            return new Decision(true, null, windowEnd);
        }

        static Decision deny(String reason) {
            return new Decision(false, reason, null);
        }
    }

    public static Decision evaluate(ShiftSpec shift,
                                    Set<DayOfWeek> weeklyOff,
                                    List<DayOverride> todaysOverrides,
                                    LocalDateTime now,
                                    int graceMinutes) {

        Decision normal = evaluateNormal(shift, weeklyOff, now, graceMinutes);

        LocalDate today = now.toLocalDate();
        LocalDateTime overrideEnd = null;
        if (todaysOverrides != null) {
            for (DayOverride o : todaysOverrides) {
                LocalDateTime from = o.from() == null ? today.atStartOfDay() : today.atTime(o.from());
                LocalDateTime to = o.to() == null ? today.atTime(LocalTime.MAX) : today.atTime(o.to());
                if (!now.isBefore(from) && !now.isAfter(to) && (overrideEnd == null || to.isAfter(overrideEnd))) {
                    overrideEnd = to;
                }
            }
        }

        if (overrideEnd == null) {
            return normal;
        }
        if (normal.allowed() && (normal.windowEnd() == null || normal.windowEnd().isAfter(overrideEnd))) {
            return normal;
        }
        return Decision.allow(overrideEnd);
    }

    private static Decision evaluateNormal(ShiftSpec shift, Set<DayOfWeek> weeklyOff, LocalDateTime now, int graceMinutes) {
        Set<DayOfWeek> off = weeklyOff == null ? EnumSet.noneOf(DayOfWeek.class) : weeklyOff;
        LocalDate today = now.toLocalDate();

        if (shift == null) {
            return Decision.deny("No shift is assigned to your account. Contact your admin.");
        }

        if (shift.alwaysOpen()) {
            if (off.contains(today.getDayOfWeek())) {
                return Decision.deny(weeklyOffMessage(today.getDayOfWeek()));
            }
            return Decision.allow(null);
        }

        if (shift.start() == null || shift.end() == null || shift.start().equals(shift.end())) {
            return Decision.deny("Your shift is not set up correctly. Contact your admin.");
        }

        boolean overnight = shift.end().isBefore(shift.start());
        Duration grace = Duration.ofMinutes(Math.max(0, graceMinutes));

        LocalDateTime bestEnd = null;
        DayOfWeek weeklyOffDay = null;

        // yesterday's shift can still be running (overnight), tomorrow's can be about to start (grace after midnight)
        for (int offset = -1; offset <= 1; offset++) {
            LocalDate shiftDate = today.plusDays(offset);
            LocalDateTime start = shiftDate.atTime(shift.start());
            LocalDateTime end = overnight ? shiftDate.plusDays(1).atTime(shift.end()) : shiftDate.atTime(shift.end());
            LocalDateTime windowStart = start.minus(grace);
            LocalDateTime windowEnd = end.plus(grace);

            if (now.isBefore(windowStart) || now.isAfter(windowEnd)) {
                continue;
            }
            if (off.contains(shiftDate.getDayOfWeek())) {
                weeklyOffDay = shiftDate.getDayOfWeek();
                continue;
            }
            if (bestEnd == null || windowEnd.isAfter(bestEnd)) {
                bestEnd = windowEnd;
            }
        }

        if (bestEnd != null) {
            return Decision.allow(bestEnd);
        }
        if (weeklyOffDay != null) {
            return Decision.deny(weeklyOffMessage(weeklyOffDay));
        }
        if (off.contains(today.getDayOfWeek())) {
            return Decision.deny(weeklyOffMessage(today.getDayOfWeek()));
        }
        return Decision.deny("Login is not allowed outside your shift (" + shift.label() + ").");
    }

    private static String weeklyOffMessage(DayOfWeek day) {
        return "Login is not allowed on your weekly off (" + day.getDisplayName(TextStyle.FULL, Locale.ENGLISH) + ").";
    }

    // ---------------------------------------------------------------------------------------------
    // helpers shared by the services
    // ---------------------------------------------------------------------------------------------

    public static String label(String name, boolean alwaysOpen, LocalTime start, LocalTime end) {
        if (alwaysOpen) {
            return name + " (24x7)";
        }
        if (start == null || end == null) {
            return name;
        }
        return name + " " + HHMM.format(start) + "-" + HHMM.format(end);
    }

    /** "SUNDAY,SATURDAY" -> {SATURDAY, SUNDAY}. Blank or unknown names are ignored. */
    public static Set<DayOfWeek> parseWeeklyOff(String csv) {
        Set<DayOfWeek> days = EnumSet.noneOf(DayOfWeek.class);
        if (csv == null || csv.isBlank()) {
            return days;
        }
        for (String part : csv.split(",")) {
            String name = part.trim().toUpperCase(Locale.ROOT);
            if (name.isEmpty()) {
                continue;
            }
            try {
                days.add(DayOfWeek.valueOf(name));
            } catch (IllegalArgumentException ignored) {
                // an unknown name is skipped instead of blocking the login
            }
        }
        return days;
    }

    public static String formatWeeklyOff(Collection<DayOfWeek> days) {
        if (days == null || days.isEmpty()) {
            return "";
        }
        return EnumSet.copyOf(days).stream().map(Enum::name).collect(Collectors.joining(","));
    }
}
