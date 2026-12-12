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

import java.util.ArrayList;
import java.util.Calendar;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Small text helpers for the weather screen. Kodi and its weather add-ons write the weather in Kodi's language;
 * when the app is set to another language, the parts that can be recognized (condition codes, wind directions,
 * weekdays) are shown in the app's language instead. Pure Java, so it's unit tested.
 */
final class WeatherText {
    private WeatherText() { }

    private static final Pattern SECONDS = Pattern.compile("^(\\d{1,2}:\\d{2}):\\d{2}(\\D.*)?$");
    /** The last number in a text, with the unit after it: "From WSW at 19 km/h" -> "19 km/h" */
    private static final Pattern SPEED = Pattern.compile("(\\d+(?:[.,]\\d+)?(?:\\s*[^\\s\\d]+)?)\\s*$");
    private static final Pattern INTEGER = Pattern.compile("\\d+");
    private static final Pattern KODI_LANGUAGE = Pattern.compile("^resource\\.language\\.([a-z]{2,3}(?:_[a-z]{2})?)$");

    /** "07:47:36" -> "07:47", "6:00:00 PM" -> "6:00 PM"; anything else as it is */
    static String withoutSeconds(String time) {
        if (time == null) return null;
        Matcher m = SECONDS.matcher(time.trim());
        if (!m.matches()) return time;
        return m.group(1) + (m.group(2) != null ? m.group(2) : "");
    }

    /** The wind text with the direction after it, unless the text already says it (Kodi's "From WSW at...") */
    static String withDirection(String wind, String direction) {
        if (isEmpty(direction)) return wind;
        if (isEmpty(wind)) return direction;
        if (wind.toLowerCase(Locale.ROOT).contains(direction.toLowerCase(Locale.ROOT))) return wind;
        return wind + " · " + direction;
    }

    /** Just the speed of a wind text ("19 km/h"), null if it has no number (e.g. "Calm") */
    static String windSpeed(String wind) {
        if (isEmpty(wind)) return null;
        Matcher m = SPEED.matcher(wind.trim());
        return m.find() ? m.group(1) : null;
    }

    /** 0 = N, 1 = NNE ... 15 = NNW, for a direction in degrees */
    static int compassPoint(double degrees) {
        double d = ((degrees % 360) + 360) % 360;
        return (int) Math.round(d / 22.5) % KodiCompass.POINTS;
    }

    /**
     * Which of Kodi's words a direction is (0-15 the compass points, 16 variable, 17 calm), in Kodi's language;
     * -1 if it isn't one of them. Where a translation uses the same word twice, the main point (N, NE...) wins.
     */
    static int compassIndexOf(String word, String kodiLanguage) {
        if (isEmpty(word)) return -1;
        String[] words = wordsOf(kodiLanguage);
        String w = word.trim();
        int found = -1;
        for (int i = 0; i < words.length; i++) {
            if (words[i].equalsIgnoreCase(w)) {
                if (found < 0 || (i < KodiCompass.POINTS && i % 2 == 0 && found % 2 == 1)) found = i;
            }
        }
        return found;
    }

    /** Kodi's word for a direction (see {@link #compassIndexOf}) in the given language, English if unknown */
    static String compassWord(int index, Locale locale) {
        String[] words = wordsOf(kodiCodeFor(locale));
        return index >= 0 && index < words.length ? words[index] : null;
    }

    private static String[] wordsOf(String kodiLanguage) {
        String[] words = kodiLanguage != null ? KodiCompass.WORDS.get(kodiLanguage) : null;
        return words != null ? words : KodiCompass.WORDS.get("en_gb");
    }

    /** The Kodi language code matching an app locale: exact (pt_br) if Kodi has it, else the first of the language */
    static String kodiCodeFor(Locale locale) {
        String language = languageOf(locale);
        String exact = language + "_" + locale.getCountry().toLowerCase(Locale.ROOT);
        if (KodiCompass.WORDS.containsKey(exact)) return exact;
        String best = null;
        for (String code : KodiCompass.WORDS.keySet()) {
            if ((code.equals(language) || code.startsWith(language + "_")) && (best == null || code.compareTo(best) < 0))
                best = code;
        }
        return best;
    }

    /** "resource.language.pl_pl" (Kodi's locale.language setting) -> "pl_pl", null if it's something else */
    static String kodiLanguage(String setting) {
        if (setting == null) return null;
        Matcher m = KODI_LANGUAGE.matcher(setting.trim().toLowerCase(Locale.ROOT));
        return m.matches() ? m.group(1) : null;
    }

    /** Whether Kodi speaks the app's language (only the language counts, not the country) */
    static boolean sameLanguage(String kodiLanguage, Locale app) {
        if (kodiLanguage == null) return true;
        String language = kodiLanguage.contains("_") ? kodiLanguage.substring(0, kodiLanguage.indexOf('_')) : kodiLanguage;
        return language.equals(languageOf(app));
    }

    /** The ISO language of a locale, with the new codes (he, id, yi) where Java still uses the old ones */
    static String languageOf(Locale locale) {
        String tag = locale.toLanguageTag();
        int dash = tag.indexOf('-');
        return (dash > 0 ? tag.substring(0, dash) : tag).toLowerCase(Locale.ROOT);
    }

    /**
     * Whether the days' dates are today, tomorrow and so on (or tomorrow onwards, then 1 is returned): checked by
     * the day of the month in each date, and the month in the first one. -1 if they aren't, or a date is missing.
     */
    static int firstDayOffset(List<String> dates, Calendar today) {
        if (dates.isEmpty()) return -1;
        for (int offset = 0; offset <= 1; offset++) {
            boolean all = true;
            for (int i = 0; i < dates.size() && all; i++) {
                Calendar day = (Calendar) today.clone();
                day.add(Calendar.DAY_OF_MONTH, offset + i);
                List<Integer> numbers = numbers(dates.get(i));
                all = numbers.contains(day.get(Calendar.DAY_OF_MONTH)) &&
                      (i > 0 || numbers.contains(day.get(Calendar.MONTH) + 1));
            }
            if (all) return offset;
        }
        return -1;
    }

    private static List<Integer> numbers(String text) {
        List<Integer> out = new ArrayList<>();
        if (text == null) return out;
        Matcher m = INTEGER.matcher(text);
        while (m.find()) {
            try {
                out.add(Integer.parseInt(m.group()));
            } catch (NumberFormatException ignored) {
            }
        }
        return out;
    }

    /** A weather condition code (0-47, the same codes as the icons) from FanartCode or an icon name like "27.png" */
    static int conditionCode(String fanartCode, String icon) {
        int code = parseCode(fanartCode);
        if (code >= 0) return code;
        if (icon == null) return -1;
        String name = icon.trim();
        int slash = Math.max(name.lastIndexOf('/'), name.lastIndexOf('\\'));
        if (slash >= 0) name = name.substring(slash + 1);
        int dot = name.lastIndexOf('.');
        if (dot > 0) name = name.substring(0, dot);
        return parseCode(name);
    }

    private static int parseCode(String text) {
        if (text == null || !text.trim().matches("\\d{1,2}")) return -1;
        int code = Integer.parseInt(text.trim());
        return code <= 47 ? code : -1;
    }

    /** A number from a property such as WindDegree ("248", "248°"), null if there is none */
    static Double degrees(String text) {
        if (text == null) return null;
        Matcher m = Pattern.compile("-?\\d+(?:[.,]\\d+)?").matcher(text);
        if (!m.find()) return null;
        try {
            return Double.parseDouble(m.group().replace(',', '.'));
        } catch (NumberFormatException e) {
            return null;
        }
    }

    private static boolean isEmpty(String s) {
        return s == null || s.trim().isEmpty();
    }
}
