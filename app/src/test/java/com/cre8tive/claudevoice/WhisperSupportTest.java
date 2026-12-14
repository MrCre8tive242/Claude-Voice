package com.cre8tive.claudevoice;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.util.Arrays;
import java.util.Collections;
import java.util.Random;

public class WhisperSupportTest {
    private static final int SR = WhisperSupport.SAMPLE_RATE;

    /** Loud noise everywhere except [quietFrom, quietTo) seconds, which is near silent. */
    private static short[] audio(double seconds, double quietFrom, double quietTo) {
        short[] a = new short[(int) (seconds * SR)];
        Random r = new Random(1);
        for (int i = 0; i < a.length; i++) {
            double t = (double) i / SR;
            boolean quiet = t >= quietFrom && t < quietTo;
            a[i] = (short) ((quiet ? 20 : 6000) * (r.nextDouble() * 2 - 1));
        }
        return a;
    }

    // ---- language mapping ----

    @Test public void languageCodes() {
        assertEquals("en", WhisperSupport.languageCode("en-US"));
        assertEquals("en", WhisperSupport.languageCode("en-GB"));
        assertEquals("es", WhisperSupport.languageCode("es-ES"));
        assertEquals("pt", WhisperSupport.languageCode("pt-BR"));
        assertEquals("de", WhisperSupport.languageCode("de_DE"));
        assertEquals("fr", WhisperSupport.languageCode(" FR "));
    }

    @Test public void emptyLanguageMeansAuto() {
        assertEquals("auto", WhisperSupport.languageCode(""));
        assertEquals("auto", WhisperSupport.languageCode("   "));
        assertEquals("auto", WhisperSupport.languageCode(null));
        assertEquals("auto", WhisperSupport.languageCode("und"));
    }

    @Test public void legacyAndroidLanguageCodes() {
        assertEquals("he", WhisperSupport.languageCode("iw-IL"));
        assertEquals("id", WhisperSupport.languageCode("in"));
    }

    // ---- prompt building ----

    @Test public void promptWithWordsAndPreviousText() {
        String p = WhisperSupport.buildPrompt(Arrays.asList("Baha Mar", "Nassau"), "We met at the resort");
        assertEquals("Names and terms: Baha Mar, Nassau. We met at the resort", p);
    }

    @Test public void promptEmptyWhenNothingToSay() {
        assertEquals("", WhisperSupport.buildPrompt(Collections.<String>emptyList(), ""));
        assertEquals("", WhisperSupport.buildPrompt(null, null));
    }

    @Test public void promptSkipsBlankWordsAndKeepsPreviousOnly() {
        assertEquals("hello there", WhisperSupport.buildPrompt(Arrays.asList(" ", null), " hello there "));
    }

    @Test public void promptWordListIsCapped() {
        String[] many = new String[200];
        for (int i = 0; i < many.length; i++) many[i] = "Word" + i;
        String p = WhisperSupport.buildPrompt(Arrays.asList(many), "");
        assertTrue(p.length() <= WhisperSupport.PROMPT_WORDS_CHARS + 40);
        assertTrue(p.startsWith("Names and terms: Word0, Word1"));
    }

    @Test public void previousTextKeepsTheEndOnAWordBoundary() {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < 100; i++) sb.append("word").append(i).append(' ');
        String p = WhisperSupport.buildPrompt(null, sb.toString());
        assertTrue(p.length() <= WhisperSupport.PROMPT_PREV_CHARS);
        assertTrue(p.endsWith("word99"));
        assertTrue(p.startsWith("word"));   // not cut mid-word
    }

    // ---- text cleanup ----

    @Test public void cleanTextRemovesNonSpeechMarkers() {
        assertEquals("", WhisperSupport.cleanText(" [BLANK_AUDIO]"));
        assertEquals("Hello there", WhisperSupport.cleanText("Hello [ Silence ] there"));
        assertEquals("ok", WhisperSupport.cleanText("(music) ok ♪"));
        assertEquals("Keep [this] and (that)", WhisperSupport.cleanText("Keep [this] and (that)"));
    }

    @Test public void joinHandlesEmptyPieces() {
        assertEquals("a b", WhisperSupport.join("a ", " b"));
        assertEquals("b", WhisperSupport.join("", "b"));
        assertEquals("a", WhisperSupport.join("a", ""));
        assertEquals("", WhisperSupport.join(null, null));
    }

    // ---- engine selection ----

    @Test public void automaticUsesWhisperOnlyWhenModelIsThere() {
        assertEquals("whisper", WhisperSupport.chooseEngine("", true, false));
        assertEquals("google", WhisperSupport.chooseEngine("", false, false));
    }

    @Test public void explicitChoicesAreRespectedWhenPossible() {
        assertEquals("google", WhisperSupport.chooseEngine("google", true, false));
        assertEquals("whisper", WhisperSupport.chooseEngine("whisper", true, false));
        assertEquals("google", WhisperSupport.chooseEngine("whisper", false, false));
    }

    @Test public void brokenWhisperFallsBackToGoogle() {
        assertEquals("google", WhisperSupport.chooseEngine("whisper", true, true));
        assertEquals("google", WhisperSupport.chooseEngine("", true, true));
    }

    // ---- chunk split ----

    @Test public void tooShortNeverSplits() {
        short[] a = audio(4.5, 5, 6);
        assertEquals(-1, WhisperSupport.findSplit(a, 0, a.length));
    }

    @Test public void splitsInTheMiddleOfTheQuietGap() {
        // 9 s of audio with a 0.6 s pause at 7.0-7.6 s: inside the last 3 s
        short[] a = audio(9, 7.0, 7.6);
        int split = WhisperSupport.findSplit(a, 0, a.length);
        assertTrue("split " + split, split >= (int) (7.0 * SR) && split <= (int) (7.6 * SR));
    }

    @Test public void ignoresQuietGapsOutsideTheLastThreeSeconds() {
        // pause at 2 s is too old; no pause in the last 3 s and under 14 s: keep recording
        short[] a = audio(9, 2.0, 2.6);
        assertEquals(-1, WhisperSupport.findSplit(a, 0, a.length));
    }

    @Test public void forcesACutAfterFourteenSecondsEvenWithoutAPause() {
        short[] a = audio(14.5, 100, 101);
        int split = WhisperSupport.findSplit(a, 0, a.length);
        assertTrue(split > 11 * SR && split < a.length);
    }

    @Test public void splitRespectsTheStartOffset() {
        short[] a = audio(20, 17.0, 17.6);   // earlier chunk already cut at 8 s
        int split = WhisperSupport.findSplit(a, 8 * SR, 18 * SR);
        assertTrue("split " + split, split >= (int) (17.0 * SR) && split <= (int) (17.6 * SR));
    }

    // ---- silence and padding ----

    @Test public void silenceIsDetected() {
        assertTrue(WhisperSupport.isSilent(new short[16000], 0, 16000));
        assertFalse(WhisperSupport.isSilent(audio(1, 100, 101), 0, SR));
    }

    @Test public void shortAudioIsPaddedToWhisperMinimum() {
        float[] f = WhisperSupport.toFloats(new short[]{16384, -16384}, 0, 2);
        assertEquals(WhisperSupport.MIN_SAMPLES, f.length);
        assertEquals(0.5f, f[0], 1e-6);
        assertEquals(-0.5f, f[1], 1e-6);
        assertEquals(0f, f[2], 0f);
    }

    @Test public void levelStaysInTheViewsRange() {
        assertEquals(-2f, WhisperSupport.levelFor(0), 1e-6);
        assertEquals(10f, WhisperSupport.levelFor(1), 1e-6);
        float mid = WhisperSupport.levelFor(0.01);
        assertTrue(mid > -2f && mid < 10f);
    }
}
