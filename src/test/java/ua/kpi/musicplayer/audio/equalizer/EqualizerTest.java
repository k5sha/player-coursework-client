package ua.kpi.musicplayer.audio.equalizer;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class EqualizerTest {

    @Test
    void valuesAboveRangeAreClampedAndReported() {
        Equalizer equalizer = new Equalizer();

        assertTrue(equalizer.setBandGainDb(Equalizer.LOW_BAND, 20.0f));
        assertEquals(12.0f, equalizer.getBandGainDb(Equalizer.LOW_BAND), 0.001f);

        assertTrue(equalizer.setBandGainDb(Equalizer.HIGH_BAND, -30.0f));
        assertEquals(-12.0f, equalizer.getBandGainDb(Equalizer.HIGH_BAND), 0.001f);
    }

    @Test
    void valuesInsideRangeAreAcceptedWithoutWarning() {
        Equalizer equalizer = new Equalizer();

        assertFalse(equalizer.setBandGainDb(Equalizer.MID_BAND, 5.0f));
        assertEquals(5.0f, equalizer.getBandGainDb(Equalizer.MID_BAND), 0.001f);
    }

    @Test
    void presetsSetExpectedBands() {
        Equalizer equalizer = new Equalizer();
        equalizer.applyPreset(Equalizer.Preset.BASS);

        assertEquals(6.0f, equalizer.getBandGainDb(Equalizer.LOW_BAND), 0.001f);
        assertEquals(0.0f, equalizer.getBandGainDb(Equalizer.MID_BAND), 0.001f);
        assertEquals(-2.0f, equalizer.getBandGainDb(Equalizer.HIGH_BAND), 0.001f);
    }
}
