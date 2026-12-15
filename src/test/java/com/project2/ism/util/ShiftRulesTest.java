package com.project2.ism.util;

import com.project2.ism.util.ShiftRules.DayOverride;
import com.project2.ism.util.ShiftRules.Decision;
import com.project2.ism.util.ShiftRules.ShiftSpec;
import org.junit.jupiter.api.Test;

import java.time.DayOfWeek;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

class ShiftRulesTest {

    private static final ShiftSpec MORNING = new ShiftSpec("Morning 09:00-18:00", false, LocalTime.of(9, 0), LocalTime.of(18, 0));
    private static final ShiftSpec NIGHT = new ShiftSpec("Night 22:00-06:00", false, LocalTime.of(22, 0), LocalTime.of(6, 0));
    private static final ShiftSpec ALWAYS = new ShiftSpec("24x7", true, null, null);
    private static final Set<DayOfWeek> SUNDAY_OFF = Set.of(DayOfWeek.SUNDAY);

    // 2026-12-14 is a Monday, 2026-12-13 a Sunday, 2026-12-12 a Saturday
    private static LocalDateTime at(int day, int hour, int minute) {
        return LocalDateTime.of(2026, 12, day, hour, minute);
    }

    private static Decision eval(ShiftSpec shift, LocalDateTime now) {
        return ShiftRules.evaluate(shift, SUNDAY_OFF, List.of(), now, 15);
    }

    @Test
    void insideTheShiftIsAllowedAndTheSessionEndsAtShiftEndPlusGrace() {
        Decision d = eval(MORNING, at(14, 10, 0));
        assertTrue(d.allowed());
        assertEquals(at(14, 18, 15), d.windowEnd());
    }

    @Test
    void graceMinutesAreAllowedBeforeAndAfterTheShift() {
        assertTrue(eval(MORNING, at(14, 8, 45)).allowed());   // 15 min before
        assertTrue(eval(MORNING, at(14, 18, 15)).allowed());  // 15 min after
    }

    @Test
    void outsideTheShiftAndGraceIsRefusedWithTheShiftInTheMessage() {
        Decision before = eval(MORNING, at(14, 8, 44));
        assertFalse(before.allowed());
        assertTrue(before.reason().contains("Morning 09:00-18:00"));
        assertFalse(eval(MORNING, at(14, 18, 16)).allowed());
        assertFalse(eval(MORNING, at(14, 23, 0)).allowed());
    }

    @Test
    void weeklyOffBlocksTheWholeDay() {
        Decision d = eval(MORNING, at(13, 10, 0)); // Sunday
        assertFalse(d.allowed());
        assertTrue(d.reason().contains("Sunday"));
    }

    @Test
    void noWeeklyOffMeansEveryDayWorks() {
        assertTrue(ShiftRules.evaluate(MORNING, Set.of(), List.of(), at(13, 10, 0), 15).allowed());
    }

    @Test
    void overnightShiftRunsPastMidnight() {
        assertTrue(eval(NIGHT, at(14, 23, 0)).allowed());     // Monday 23:00
        Decision afterMidnight = eval(NIGHT, at(15, 2, 0));   // Tuesday 02:00, still Monday's shift
        assertTrue(afterMidnight.allowed());
        assertEquals(at(15, 6, 15), afterMidnight.windowEnd());
        assertFalse(eval(NIGHT, at(15, 12, 0)).allowed());    // midday is outside
    }

    @Test
    void overnightShiftBelongsToTheDayItStartsOn() {
        // Saturday night shift that runs into Sunday morning: a Saturday shift, so not blocked by the Sunday off
        assertTrue(eval(NIGHT, at(13, 2, 0)).allowed());
        // Sunday night shift: Sunday is the weekly off, so it is blocked, also after midnight on Monday
        Decision sundayNight = eval(NIGHT, at(13, 23, 0));
        assertFalse(sundayNight.allowed());
        assertTrue(sundayNight.reason().contains("Sunday"));
        Decision mondayEarly = eval(NIGHT, at(14, 2, 0));
        assertFalse(mondayEarly.allowed());
        assertTrue(mondayEarly.reason().contains("Sunday"));
    }

    @Test
    void graceBeforeAShiftThatStartsJustAfterMidnightCountsForTheNextDay() {
        ShiftSpec early = new ShiftSpec("Early 00:05-08:00", false, LocalTime.of(0, 5), LocalTime.of(8, 0));
        // Sunday 23:55 is 10 minutes before Monday's shift: allowed, because the shift day (Monday) is not off
        assertTrue(ShiftRules.evaluate(early, SUNDAY_OFF, List.of(), at(13, 23, 55), 15).allowed());
    }

    @Test
    void alwaysOpenShiftHasNoEndButStillHonoursTheWeeklyOff() {
        Decision monday = eval(ALWAYS, at(14, 3, 0));
        assertTrue(monday.allowed());
        assertNull(monday.windowEnd());
        assertFalse(eval(ALWAYS, at(13, 3, 0)).allowed());
    }

    @Test
    void aWholeDayOverrideAllowsLoginOnAWeeklyOff() {
        Decision d = ShiftRules.evaluate(MORNING, SUNDAY_OFF, List.of(new DayOverride(null, null)), at(13, 10, 0), 15);
        assertTrue(d.allowed());
        assertEquals(at(13, 23, 59).toLocalDate(), d.windowEnd().toLocalDate());
    }

    @Test
    void aTimedOverrideOnlyCoversItsWindow() {
        List<DayOverride> overrides = List.of(new DayOverride(LocalTime.of(19, 0), LocalTime.of(21, 0)));
        Decision inside = ShiftRules.evaluate(MORNING, SUNDAY_OFF, overrides, at(14, 20, 0), 15);
        assertTrue(inside.allowed());
        assertEquals(at(14, 21, 0), inside.windowEnd());
        assertFalse(ShiftRules.evaluate(MORNING, SUNDAY_OFF, overrides, at(14, 22, 0), 15).allowed());
    }

    @Test
    void anOverrideNeverShortensAnAlreadyAllowedShift() {
        List<DayOverride> overrides = List.of(new DayOverride(LocalTime.of(9, 0), LocalTime.of(10, 0)));
        Decision d = ShiftRules.evaluate(MORNING, SUNDAY_OFF, overrides, at(14, 9, 30), 15);
        assertTrue(d.allowed());
        assertEquals(at(14, 18, 15), d.windowEnd());
    }

    @Test
    void aBrokenShiftIsRefusedWithAClearMessage() {
        ShiftSpec broken = new ShiftSpec("Broken", false, LocalTime.of(9, 0), LocalTime.of(9, 0));
        assertFalse(eval(broken, at(14, 9, 0)).allowed());
        assertFalse(ShiftRules.evaluate(null, SUNDAY_OFF, List.of(), at(14, 9, 0), 15).allowed());
    }

    @Test
    void weeklyOffIsParsedAndFormatted() {
        assertEquals(Set.of(DayOfWeek.SATURDAY, DayOfWeek.SUNDAY), ShiftRules.parseWeeklyOff("sunday, SATURDAY"));
        assertEquals(Set.of(DayOfWeek.SUNDAY), ShiftRules.parseWeeklyOff("SUNDAY,FUNDAY,"));
        assertTrue(ShiftRules.parseWeeklyOff(null).isEmpty());
        assertTrue(ShiftRules.parseWeeklyOff("").isEmpty());
        assertEquals("SATURDAY,SUNDAY", ShiftRules.formatWeeklyOff(Set.of(DayOfWeek.SUNDAY, DayOfWeek.SATURDAY)));
        assertEquals("", ShiftRules.formatWeeklyOff(Set.of()));
    }

    @Test
    void labelsAreReadable() {
        assertEquals("Morning 09:00-18:00", ShiftRules.label("Morning", false, LocalTime.of(9, 0), LocalTime.of(18, 0)));
        assertEquals("24x7 (24x7)", ShiftRules.label("24x7", true, null, null));
    }
}
