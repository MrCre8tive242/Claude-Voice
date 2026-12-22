package com.cre8tive.claudevoice;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;

import org.junit.Test;

public class ReadinessTest {
    @Test public void readyHasNothingToFix() {
        Readiness r = Readiness.of(true, true, true, true, true, "");
        assertEquals(Readiness.Fix.NONE, r.fix);
        assertEquals("Ready to dictate", r.title);
        assertNull(r.button);
    }

    @Test public void showsTheFirstThingThatIsBroken() {
        assertEquals(Readiness.Fix.MIC, Readiness.of(false, false, false, true, false, "").fix);
        assertEquals(Readiness.Fix.BUBBLE, Readiness.of(true, false, false, true, false, "").fix);
        assertEquals(Readiness.Fix.SPEECH, Readiness.of(true, true, false, true, false, "").fix);
        Readiness key = Readiness.of(true, true, true, true, false, "");
        assertEquals(Readiness.Fix.KEY, key.fix);
        assertNotNull(key.button);
    }

    @Test public void noKeyIsFineWhenCleanupIsOff() {
        Readiness r = Readiness.of(true, true, true, false, false, Readiness.KEY_REJECTED);
        assertEquals(Readiness.Fix.NONE, r.fix);
        assertNull(r.button);
    }

    @Test public void remembersAccountProblemsOnly() {
        assertEquals(Readiness.KEY_REJECTED, Readiness.accountProblem("Claude error 401: invalid x-api-key"));
        assertEquals(Readiness.NO_CREDIT, Readiness.accountProblem("Claude error 400: Your credit balance is too low to access the API"));
        assertEquals("", Readiness.accountProblem("Couldn't reach Claude"));
        assertEquals("", Readiness.accountProblem("Claude error 529: Overloaded"));
        assertEquals("", Readiness.accountProblem(null));
        assertEquals("API key not accepted", Readiness.of(true, true, true, true, true, Readiness.KEY_REJECTED).title);
        assertEquals("Out of Claude credit", Readiness.of(true, true, true, true, true, Readiness.NO_CREDIT).title);
    }
}
