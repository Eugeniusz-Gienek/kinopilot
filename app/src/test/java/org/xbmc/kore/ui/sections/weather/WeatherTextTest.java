/*
 * Copyright 2026 Eugeniusz-Gienek
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *      http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */
package org.xbmc.kore.ui.sections.weather;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.util.Arrays;
import java.util.Calendar;
import java.util.Collections;
import java.util.Locale;

public class WeatherTextTest {
    private static final Locale POLISH = new Locale("pl", "PL");

    @Test
    public void secondsAreDropped() {
        assertEquals("07:47", WeatherText.withoutSeconds("07:47:36"));
        assertEquals("18:00", WeatherText.withoutSeconds("18:00:00"));
        assertEquals("6:00 PM", WeatherText.withoutSeconds("6:00:00 PM"));
        assertEquals("18:00", WeatherText.withoutSeconds("18:00"));
        assertEquals("sob.", WeatherText.withoutSeconds("sob."));
        assertNull(WeatherText.withoutSeconds(null));
    }

    @Test
    public void directionIsNotRepeated() {
        assertEquals("Od zach.-pd.-zach. do 19 km/h",
                     WeatherText.withDirection("Od zach.-pd.-zach. do 19 km/h", "zach.-pd.-zach."));
        assertEquals("19 km/h · WSW", WeatherText.withDirection("19 km/h", "WSW"));
        assertEquals("19 km/h", WeatherText.withDirection("19 km/h", null));
        assertEquals("WSW", WeatherText.withDirection(null, "WSW"));
    }

    @Test
    public void windSpeed() {
        assertEquals("19 km/h", WeatherText.windSpeed("Od zach.-pd.-zach. do 19 km/h"));
        assertEquals("19 km/h", WeatherText.windSpeed("Aus WSW mit 19 km/h"));
        assertEquals("19 км/год", WeatherText.windSpeed("З ЗПдЗ у 19 км/год"));
        assertEquals("4.5 m/s", WeatherText.windSpeed("4.5 m/s"));
        assertEquals("12", WeatherText.windSpeed("12"));
        assertNull(WeatherText.windSpeed("spokojnie"));
        assertNull(WeatherText.windSpeed(null));
    }

    @Test
    public void compass() {
        assertEquals(0, WeatherText.compassPoint(0));
        assertEquals(0, WeatherText.compassPoint(355));
        assertEquals(11, WeatherText.compassPoint(248));
        assertEquals(4, WeatherText.compassPoint(-270));

        // Kodi's Polish words, back to the compass point
        assertEquals(11, WeatherText.compassIndexOf("zach.-pd.-zach.", "pl_pl"));
        assertEquals(8, WeatherText.compassIndexOf("płd.", "pl_pl"));
        // The Polish translation has the same word for NNE and NE: NE wins
        assertEquals(2, WeatherText.compassIndexOf("pn.-wsch.", "pl_pl"));
        assertEquals(KodiCompass.CALM, WeatherText.compassIndexOf("spokojnie", "pl_pl"));
        assertEquals(1, WeatherText.compassIndexOf("NNO", "de_de"));
        assertEquals(-1, WeatherText.compassIndexOf("somewhere", "pl_pl"));

        assertEquals("WSW", WeatherText.compassWord(11, Locale.ENGLISH));
        assertEquals("zach.-pd.-zach.", WeatherText.compassWord(11, POLISH));
        assertEquals("NNO", WeatherText.compassWord(1, Locale.GERMAN));
        assertEquals("Calm", WeatherText.compassWord(KodiCompass.CALM, Locale.US));
    }

    @Test
    public void languages() {
        assertEquals("pl_pl", WeatherText.kodiLanguage("resource.language.pl_pl"));
        assertEquals("ast_es", WeatherText.kodiLanguage("resource.language.ast_es"));
        assertNull(WeatherText.kodiLanguage("polish"));

        assertFalse(WeatherText.sameLanguage("pl_pl", Locale.ENGLISH));
        assertTrue(WeatherText.sameLanguage("en_gb", Locale.US));
        assertTrue(WeatherText.sameLanguage("pl_pl", POLISH));
        assertTrue(WeatherText.sameLanguage("he_il", new Locale("iw")));
        // Unknown: Kodi's words stay
        assertTrue(WeatherText.sameLanguage(null, Locale.ENGLISH));

        assertEquals("pt_br", WeatherText.kodiCodeFor(new Locale("pt", "BR")));
        assertEquals("pl_pl", WeatherText.kodiCodeFor(POLISH));
    }

    @Test
    public void daysFromToday() {
        Calendar today = Calendar.getInstance();
        today.set(2026, Calendar.DECEMBER, 12);
        assertEquals(0, WeatherText.firstDayOffset(Arrays.asList("12.12.2026", "13.12.2026", "14.12.2026"), today));
        assertEquals(1, WeatherText.firstDayOffset(Arrays.asList("12/13/2026", "12/14/2026"), today));
        assertEquals(-1, WeatherText.firstDayOffset(Arrays.asList("Sat", "Sun"), today));
        assertEquals(-1, WeatherText.firstDayOffset(Arrays.asList("12.12.2026", null), today));
        assertEquals(-1, WeatherText.firstDayOffset(Collections.emptyList(), today));

        Calendar newYearsEve = Calendar.getInstance();
        newYearsEve.set(2026, Calendar.DECEMBER, 31);
        assertEquals(0, WeatherText.firstDayOffset(Arrays.asList("31.12.2026", "01.01.2027"), newYearsEve));
    }

    @Test
    public void conditionCodes() {
        assertEquals(27, WeatherText.conditionCode("27", null));
        assertEquals(27, WeatherText.conditionCode(null, "27.png"));
        assertEquals(16, WeatherText.conditionCode(null, "resource://resource.images.weathericons.default/16.png"));
        assertEquals(-1, WeatherText.conditionCode(null, "na.png"));
        assertEquals(-1, WeatherText.conditionCode("99", null));
        assertEquals(-1, WeatherText.conditionCode(null, null));

        assertEquals(248.0, WeatherText.degrees("248°"), 0.001);
        assertNull(WeatherText.degrees("WSW"));
    }
}
