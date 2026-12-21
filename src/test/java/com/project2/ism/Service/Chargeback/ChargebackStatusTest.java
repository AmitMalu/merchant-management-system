package com.project2.ism.Service.Chargeback;

import com.project2.ism.Model.Chargeback.ChargebackStatus;
import org.junit.jupiter.api.Test;

import static com.project2.ism.Model.Chargeback.ChargebackStatus.*;
import static org.junit.jupiter.api.Assertions.*;

/** The moves on the approved flowchart, and nothing else. */
class ChargebackStatusTest {

    @Test
    void theMovesOfTheApprovedFlow_areAllowed() {
        assertTrue(RAISED.canMoveTo(UNDER_REVIEW));
        assertTrue(UNDER_REVIEW.canMoveTo(EVIDENCE_REQUIRED));
        assertTrue(EVIDENCE_REQUIRED.canMoveTo(UNDER_REVIEW));      // the merchant replied
        assertTrue(UNDER_REVIEW.canMoveTo(RESPONDED));              // admin wrote to the bank
        assertTrue(RESPONDED.canMoveTo(EVIDENCE_REQUIRED));         // the bank wants more: the loop of steps 5 to 8
        assertTrue(RESPONDED.canMoveTo(WON));
        assertTrue(RESPONDED.canMoveTo(LOST));
        assertTrue(WON.canMoveTo(CLOSED));
        assertTrue(LOST.canMoveTo(CLOSED));
    }

    @Test
    void aDecidedCaseNeverGoesBackToWork() {
        for (ChargebackStatus open : new ChargebackStatus[]{RAISED, UNDER_REVIEW, EVIDENCE_REQUIRED, RESPONDED}) {
            assertFalse(WON.canMoveTo(open), "WON -> " + open);
            assertFalse(LOST.canMoveTo(open), "LOST -> " + open);
            assertFalse(CLOSED.canMoveTo(open), "CLOSED -> " + open);
        }
        assertFalse(WON.canMoveTo(LOST));
        assertFalse(LOST.canMoveTo(WON));
    }

    @Test
    void aClosedCaseHasNoMoves() {
        for (ChargebackStatus s : values()) {
            assertFalse(CLOSED.canMoveTo(s), "CLOSED -> " + s);
        }
    }

    @Test
    void aMoveToTheSameStatus_isNotAMove() {
        for (ChargebackStatus s : values()) {
            assertFalse(s.canMoveTo(s));
        }
        assertFalse(UNDER_REVIEW.canMoveTo(null));
    }

    @Test
    void aFreshCaseCannotJumpToADecision() {
        assertFalse(RAISED.canMoveTo(WON));
        assertFalse(RAISED.canMoveTo(LOST));
        assertFalse(RAISED.canMoveTo(RESPONDED));
    }

    @Test
    void onlyTheFourWorkingStatusesAreOpen() {
        assertTrue(RAISED.isOpen() && UNDER_REVIEW.isOpen() && EVIDENCE_REQUIRED.isOpen() && RESPONDED.isOpen());
        assertFalse(WON.isOpen() || LOST.isOpen() || CLOSED.isOpen());
        assertEquals(4, OPEN.size());
    }

    @Test
    void labelsMatchTheScreens() {
        assertEquals("Evidence Required", EVIDENCE_REQUIRED.label());
        assertEquals("Under Review", UNDER_REVIEW.label());
    }
}
