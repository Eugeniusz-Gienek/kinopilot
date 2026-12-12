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

import java.util.HashMap;
import java.util.Map;

/**
 * Kodi's words for the wind directions in each of its languages (its strings 71-87: N, NNE ... NNW, variable,
 * and 1410: calm). Weather add-ons write the wind direction with these words, in Kodi's language, so this is how a
 * direction is recognized and then shown in the app's language. Generated from Kodi's language files; languages
 * whose words are all the English ones are left out.
 */
final class KodiCompass {
    private KodiCompass() { }

    static final int POINTS = 16, VARIABLE = 16, CALM = 17;

    /** Kodi language code (as in resource.language.pl_pl) to its 18 words */
    static final Map<String, String[]> WORDS = new HashMap<>();

    private static void put(String language, String... words) {
        WORDS.put(language, words);
    }

    static {
        put("af_za", "N", "NNO", "NO", "ONO", "O", "OSO", "SO", "SSO", "S", "SSW", "SW", "WSW", "W", "WNW", "NW", "NNW", "VAR", "Kalm");
        put("am_et", "\u1230", "\u1230.\u1230.\u121d", "\u1230.\u121d", "\u121d.\u1230.\u121d", "\u121d", "\u121d.\u1230.\u121d", "\u12f0.\u121d", "\u12f0.\u12f0.\u121d", "\u12f0", "\u12f0.\u12f0.\u121d", "\u12f0.\u121d", "\u121d.\u12f0.\u121d", "\u121d", "\u121d.\u12f0.\u121d", "\u1230.\u121d", "\u1230.\u1230.\u121d", "VAR", "\u12e8\u1270\u1228\u130b\u130b");
        put("ar_sa", "\u0634\u0645\u0627\u0644", "\u0634\u0645\u0627\u0644/\u0634\u0645\u0627\u0644 \u0634\u0631\u0642\u064a", "\u0634\u0645\u0627\u0644 \u0634\u0631\u0642\u064a", "\u0634\u0631\u0642/\u0634\u0645\u0627\u0644 \u0634\u0631\u0642\u064a", "\u0634\u0631\u0642", "\u0634\u0631\u0642/\u062c\u0646\u0648\u0628 \u0634\u0631\u0642\u064a", "\u062c\u0646\u0648\u0628 \u0634\u0631\u0642\u064a", "\u062c\u0646\u0648\u0628/\u062c\u0646\u0648\u0628 \u0634\u0631\u0642\u064a", "\u062c\u0646\u0648\u0628", "\u062c\u0646\u0648\u0628/\u062c\u0646\u0648\u0628 \u063a\u0631\u0628\u064a", "\u062c\u0646\u0648\u0628 \u063a\u0631\u0628\u064a", "\u063a\u0631\u0628/\u062c\u0646\u0648\u0628 \u063a\u0631\u0628\u064a", "\u063a\u0631\u0628", "\u063a\u0631\u0628/\u0634\u0645\u0627\u0644 \u063a\u0631\u0628\u064a", "\u0634\u0645\u0627\u0644 \u063a\u0631\u0628\u064a", "\u0634\u0645\u0627\u0644/\u0634\u0645\u0627\u0644 \u063a\u0631\u0628\u064a", "VAR", "\u0647\u0627\u062f\u0626");
        put("ast_es", "N", "NNE", "NE", "ENE", "E", "ESE", "SE", "SSE", "S", "SSO", "SO", "OSO", "O", "ONO", "NO", "NNO", "VAR", "Calm");
        put("az_az", "\u015em", "\u015em\u015em\u015e", "\u015em\u015e", "\u015e\u015em\u015e", "\u015e", "\u015eC\u015e", "C\u015e", "CC\u015e", "C", "CCQ", "CQ", "QCQ", "Q", "Q\u015emQ", "\u015emQ", "\u015em\u015emQ", "VAR", "Calm");
        put("be_by", "\u041f\u043d", "\u041f\u043d\u041f\u043d\u0423", "\u041f\u043d\u0423", "\u0423\u041f\u043d\u0423", "\u0423", "\u0423\u041f\u0434\u0423", "\u041f\u0434\u0423", "\u041f\u0434\u041f\u0434\u0423", "\u041f\u0434", "\u041f\u0434\u041f\u0434\u0417", "\u041f\u0434\u0417", "\u0423\u041f\u0434\u0417", "\u0417", "\u0417\u041f\u043d\u0417", "\u041f\u043d\u0417", "\u041f\u043d\u041f\u043d\u0417", "VAR", "\u0426\u0456\u0448\u044b\u043d\u044f");
        put("bg_bg", "\u0421", "\u0421\u0421\u0418", "\u0421\u0418", "\u0418\u0421\u0418", "\u0418", "\u0418\u042e\u0418", "\u042e\u0418", "\u042e\u042e\u0418", "\u042e", "\u0421\u0421\u0417", "\u0421\u0417", "\u0417\u042e\u0417", "\u0417", "\u0417\u0421\u0417", "\u0421\u0417", "\u0421\u0421\u0417", "\u041f\u0440\u043e\u043c\u0435\u043d\u043b\u0438\u0432\u0430", "\u0421\u043f\u043e\u043a\u043e\u0439\u043d\u043e");
        put("bs_ba", "S", "SSI", "SI", "ISI", "I", "IJI", "JI", "JJI", "J", "JJZ", "JZ", "ZJZ", "Z", "ZSZ", "SZ", "SSZ", "VAR", "Blago");
        put("ca_es", "N", "NNE", "NE", "ENE", "E", "ESE", "SE", "SSE", "S", "SSO", "SO", "OSO", "O", "ONO", "NO", "NNO", "VAR", "Calma");
        put("cs_cz", "S", "SSV", "SV", "VSV", "V", "VJV", "JV", "JJV", "J", "JJZ", "JZ", "ZJZ", "Z", "ZSZ", "SZ", "SSZ", "prom\u011bnliv\u00fd", "Bezv\u011bt\u0159\u00ed");
        put("cy_gb", "G", "GGD", "GD", "DGD", "D", "DDeD", "DeD", "DeDeD", "De", "DeDeG", "DeGo", "GoDeG", "Go", "GoGGo", "GGo", "GGGo", "VAR", "Llonydd");
        put("da_dk", "N", "NN\u00d8", "N\u00d8", "\u00d8N\u00d8", "\u00d8", "\u00d8S\u00d8", "S\u00d8", "SS\u00d8", "S", "SSV", "SV", "VSV", "V", "VNV", "NV", "NNV", "VAR", "Stille");
        put("de_de", "N", "NNO", "NO", "ONO", "O", "OSO", "SO", "SSO", "S", "SSW", "SW", "WSW", "W", "WNW", "NW", "NNW", "VAR", "Windstill");
        put("el_gr", "\u0392", "\u0392\u0392\u0391", "\u0392\u0391", "\u0391\u0392\u0391", "\u0391", "\u0391\u039d\u0391", "\u039d\u0391", "\u039d\u039d\u0391", "\u039d", "\u039d\u039d\u0394", "\u039d\u0394", "\u0394\u039d\u0394", "\u0394", "\u0394\u0392\u0394", "\u0392\u0394", "\u0392\u0392\u0394", "\u039c\u0395\u03a4", "\u0386\u03c0\u03bd\u03bf\u03b9\u03b1");
        put("en_gb", "N", "NNE", "NE", "ENE", "E", "ESE", "SE", "SSE", "S", "SSW", "SW", "WSW", "W", "WNW", "NW", "NNW", "VAR", "Calm");
        put("eo", "N", "NNOr", "NOr", "OrNOr", "Or", "OrSOr", "SOr", "SSOr", "S", "SSOk", "SOk", "OkSOk", "Ok", "OkNOk", "NOk", "NNOk", "variema", "Kvieto");
        put("es_ar", "N", "N/NE", "NE", "E/NE", "E", "E/SE", "SE", "S/SE", "S", "S/SO", "SO", "O/SO", "O", "O/NO", "NO", "N/NO", "VAR", "Calma");
        put("es_es", "N", "NNE", "NE", "ENE", "E", "ESE", "SE", "SSE", "S", "SSO", "SO", "OSO", "O", "ONO", "NO", "NNO", "VAR", "Calma");
        put("es_mx", "N", "NNE", "NE", "ENE", "E", "ESE", "SE", "SSE", "S", "SSO", "SO", "OSO", "O", "ONO", "NO", "NNO", "VAR", "Calma");
        put("et_ee", "P\u00f5hi", "P\u00f5hjakirre", "Kirre", "Idakirre", "Ida", "Idakagu", "Kagu", "L\u00f5unakagu", "L\u00f5una", "L\u00f5unaedel", "Edel", "L\u00e4\u00e4needel", "L\u00e4\u00e4s", "L\u00e4\u00e4neloode", "Loode", "P\u00f5hjaloode", "Muutuja", "vaikne");
        put("eu_es", "I", "IIE", "IE", "EIE", "E", "EHE", "HE", "HHE", "H", "HHM", "HM", "MHM", "M", "MIM", "IM", "IIM", "BAR", "Bare");
        put("fa_ir", "\u0634\u0645\u0627\u0644", "\u0634\u0645\u0627\u0644 \u0634\u0631\u0642 \u0634\u0645\u0627\u0644\u06cc", "\u0634\u0645\u0627\u0644 \u0634\u0631\u0642", "\u0634\u0631\u0642 \u0634\u0645\u0627\u0644 \u0634\u0631\u0642", "\u0634\u0631\u0642", "\u0634\u0631\u0642 \u062c\u0646\u0648\u0628 \u0634\u0631\u0642", "\u062c\u0646\u0648\u0628 \u0634\u0631\u0642", "\u062c\u0646\u0648\u0628 \u0634\u0631\u0642 \u062c\u0646\u0648\u0628\u06cc", "\u062c\u0646\u0648\u0628", "\u062c\u0646\u0648\u0628 \u063a\u0631\u0628 \u062c\u0646\u0648\u0628\u06cc", "\u062c\u0646\u0648\u0628 \u063a\u0631\u0628", "\u063a\u0631\u0628 \u062c\u0646\u0648\u0628 \u063a\u0631\u0628", "\u063a\u0631\u0628", "\u063a\u0631\u0628 \u0634\u0645\u0627\u0644 \u063a\u0631\u0628", "\u0634\u0645\u0627\u0644 \u063a\u0631\u0628", "\u0634\u0645\u0627\u0644 \u063a\u0631\u0628 \u0634\u0645\u0627\u0644\u06cc", "\u202b\u0645\u062a\u063a\u06cc\u0631", "\u0645\u0644\u0627\u06cc\u0645");
        put("fi_fi", "Pohjoisesta", "Pohjoiskoillisesta", "Koillisesta", "It\u00e4koillisesta", "Id\u00e4st\u00e4", "It\u00e4kaakosta", "Kaakosta", "Etel\u00e4kaakosta", "Etel\u00e4st\u00e4", "Etel\u00e4lounaasta", "Lounaasta", "L\u00e4nsilounaasta", "L\u00e4nnest\u00e4", "L\u00e4nsiluoteesta", "Luoteesta", "Pohjoisluoteesta", "Vaihteleva", "Tyynt\u00e4");
        put("fil", "H", "HHS", "HS", "SHS", "S", "STS", "TS", "TTS", "T", "TTK", "TK", "KTK", "K", "KHK", "HK", "HHK", "IBA", "Calm");
        put("fo_fo", "N", "NNE", "NE", "ENE", "E", "ESE", "SE", "SSE", "S", "SSV", "SV", "VSV", "V", "VNV", "NV", "NNV", "VAR", "Stilt");
        put("fr_ca", "N", "NNE", "NE", "ENE", "E", "ESE", "SE", "SSE", "S", "SSO", "SO", "OSO", "O", "ONO", "NO", "NNO", "VAR", "Calme");
        put("fr_fr", "N", "NNE", "NE", "ENE", "E", "ESE", "SE", "SSE", "S", "SSO", "SO", "OSO", "O", "ONO", "NO", "NNO", "VAR", "Calme");
        put("ga_ie", "N", "NNE", "NO", "ONE", "E", "ICE", "SE", "SSE", "S", "SSW", "EN", "WSW", "W", "WNW", "NW", "NNW", "VAR", "Suaimhneas");
        put("gl_es", "N", "NNE", "NE", "ENE", "E", "ESE", "SE", "SSE", "S", "SSO", "SO", "OSO", "O", "ONO", "NO", "NNO", "VAR", "Maino");
        put("he_il", "\u05e6", "\u05e6-\u05e6-\u05de\u05d6", "\u05e6-\u05de\u05d6", "\u05de\u05d6-\u05e6-\u05de\u05d6", "\u05de\u05d6", "\u05de\u05d6-\u05d3-\u05de\u05d6", "\u05d3-\u05de\u05d6", "\u05d3-\u05d3-\u05de\u05d6", "\u05d3", "\u05d3-\u05d3-\u05de\u05e2", "\u05d3-\u05de\u05e2", "\u05de\u05e2-\u05d3-\u05de\u05e2", "\u05de\u05e2", "\u05de\u05e2-\u05e6-\u05de\u05e2", "\u05e6-\u05de\u05e2", "\u05e6-\u05e6-\u05de\u05e2", "VAR", "\u05e8\u05d2\u05d5\u05e2");
        put("hi_in", "N", "NNE", "NE", "ENE", "E", "ESE", "SE", "SSE", "S", "SSW", "SW", "WSW", "\u091f\u0947\u0915\u0947", "WNW", "NW", "NNW", "VAR", "Calm");
        put("hr_hr", "S", "S-SI", "SI", "I-SI", "I", "I-JI", "JI", "J-JI", "J", "J-JZ", "JZ", "Z-JZ", "Z", "Z-SZ", "SZ", "S-SZ", "VAR", "Mirno");
        put("hu_hu", "\u00c9", "\u00c9\u00c9K", "\u00c9K", "K\u00c9K", "K", "KDK", "DK", "DDK", "D", "DDNY", "DNY", "NYDNY", "NY", "NY\u00c9NY", "\u00c9NY", "\u00c9\u00c9NY", "V\u00c1LT", "Nyugodt");
        put("hy_am", "\u0540\u057d", "\u0540\u057d\u0540\u057d\u0531\u0565", "\u0540\u057d\u0531\u0565", "\u0531\u0565\u2024 \u0540\u057d\u2024 \u0531\u0565\u2024", "E", "ESE", "SE", "SSE", "S", "SSW", "SW", "WSW", "\u053c\u0561\u057e", "WNW", "NW", "NNW", "VAR", "Calm");
        put("id_id", "U", "UTL", "TL", "TTL", "T", "TTG", "TG", "STG", "S", "SBD", "BD", "BBD", "B", "BL", "BL", "UBL", "VAR", "Tenang");
        put("is_is", "N", "NNA", "NA", "ANA", "A", "ASA", "SA", "SSA", "S", "SSV", "SV", "VSV", "V", "VNV", "NV", "NNV", "VAR", "Logn");
        put("it_it", "N", "NNE", "NE", "ENE", "E", "ESE", "SE", "SSE", "S", "SSO", "SO", "OSO", "O", "ONO", "NO", "NNO", "VAR", "Calmo");
        put("ja_jp", "\u5317", "\u5317\u5317\u6771", "\u5317\u6771", "\u6771\u5317\u6771", "\u6771", "\u6771\u5357\u6771", "\u5357\u6771", "\u5357\u5357\u6771", "\u5357", "\u5357\u5357\u897f", "\u5357\u897f", "\u897f\u5357\u897f", "\u897f", "\u897f\u5317\u897f", "\u5317\u897f", "\u5317\u5317\u897f", "\u4e0d\u5b9a", "\u304a\u3060\u3084\u304b");
        put("ko_kr", "\ubd81", "\ubd81\ubd81\ub3d9", "\ubd81\ub3d9", "\ub3d9\ubd81\ub3d9", "\ub3d9", "\ub3d9\ub0a8\ub3d9", "\ub0a8\ub3d9", "\ub0a8\ub0a8\ub3d9", "\ub0a8", "\ub0a8\ub0a8\uc11c", "\ub0a8\uc11c", "\uc11c\ub0a8\uc11c", "\uc11c", "\uc11c\ubd81\uc11c", "\ubd81\uc11c", "\ubd81\ubd81\uc11c", "\uac00\ubcc0", "\uace0\uc694\ud568");
        put("lt_lt", "\u0160", "\u0160\u0160R", "\u0160R", "R\u0160R", "R", "RPR", "PR", "PPR", "P", "PPV", "PV", "VPV", "V", "V\u0160V", "\u0160V", "\u0160\u0160V", "KINT", "Ramu");
        put("lv_lv", "Z", "ZZA", "ZA", "AZA", "A", "ADA", "DA", "DDA", "D", "DDR", "DR", "RDR", "R", "RZR", "ZR", "ZZR", "VAR", "mier\u012bgs");
        put("mi", "N", "NNE", "NE", "ENE", "E", "ESE", "SE", "SSE", "S", "SSW", "SW", "WSW", "W", "WNW", "NW", "NNW", "T\u0101upe", "Marino");
        put("mk_mk", "\u0421", "\u0421\u0421\u0418", "\u0421\u0418", "\u0418\u0421\u0418", "\u0418", "\u0418\u0408\u0418", "\u0408\u0418", "\u0408\u0408\u0418", "\u0408", "\u0408\u0408\u0417", "\u0408\u0417", "\u0417\u0408\u0417", "\u0417", "\u0417\u0421\u0417", "\u0421\u0417", "\u0421\u0421\u0417", "\u0412\u0410\u0420", "\u0411\u043b\u0430\u0433\u043e");
        put("ml_in", "\u0d28", "\u0d28\u0d28\u0d07", "\u0d28\u0d07", "\u0d07\u0d28\u0d46", "\u0d07", "\u0d07\u0d38\u0d07", "\u0d38\u0d07", "\u0d38\u0d38\u0d07", "\u0d38", "\u0d38\u0d38\u0d35", "\u0d38 \u0d35", "\u0d38 \u0d35 \u0d38", "\u0d35", "\u0d35 \u0d28 \u0d35", "\u0d28 \u0d35", "\u0d28 \u0d28 \u0d35", "\u0d35 \u0d05 \u0d7c", "Calm");
        put("mn_mn", "\u0425", "\u0417\u0425\u0425", "\u0417\u0425", "\u0417\u0417\u0425", "\u0417", "\u0417\u0417\u0423", "\u0417\u0423", "\u0417\u0423\u0423", "\u0423", "\u0411\u0423\u0423", "\u0411\u0423", "\u0411\u0411\u0423", "\u0411", "\u0411\u0411\u0425", "\u0411\u0425", "\u0411\u0425\u0425", "\u0422\u0422\u0413", "Calm");
        put("ms_my", "U", "UTL", "TL", "TTL", "T", "TTE", "TE", "STE", "S", "SBD", "BD", "BBD", "B", "WNL", "BL", "UBL", "VAR", "Tenang");
        put("mt_mt", "T", "T-G", "G", "G-L", "L", "L-X", "X", "X-N", "N", "N-Lb", "Lb", "Lb-P", "P", "P-M", "M", "M-T", "VAR", "Kalm");
        put("my_mm", "\u1019\u103c\u1031\u102c\u1000\u103a", "\u1019\u103c\u1031\u102c\u1000\u103a\u1019\u103c\u1031\u102c\u1000\u103a\u101b\u103e\u1031\u1037", "\u1021\u101b\u103e\u1031\u1037\u1019\u103c\u1031\u102c\u1000\u103a", "\u1021\u101b\u103e\u1031\u1037\u1019\u103c\u1031\u102c\u1000\u103a\u101b\u103e\u1031\u1037", "\u1021\u101b\u103e\u1031\u1037", "\u1021\u101b\u103e\u1031\u1037\u1010\u1031\u102c\u1004\u103a\u1021\u101b\u103e\u1031\u1037", "\u1021\u101b\u103e\u1031\u1037\u1010\u1031\u102c\u1004\u103a", "\u1010\u1031\u102c\u1004\u103a\u1010\u1031\u102c\u1004\u103a\u1021\u101b\u103e\u1031\u1037", "\u1010\u1031\u102c\u1004\u103a", "\u1010\u1031\u102c\u1004\u103a\u1010\u1031\u102c\u1004\u103a\u1014\u1031\u102c\u1000\u103a", "\u1021\u1014\u1031\u102c\u1000\u103a\u1010\u1031\u102c\u1004\u103a", "\u1021\u1014\u1031\u102c\u1000\u103a\u1010\u1031\u102c\u1004\u103a\u1021\u1014\u1031\u102c\u1000\u103a", "\u1021\u1014\u1031\u102c\u1000\u103a", "WNW", "NW", "NNW", "VAR", "Calm");
        put("nb_no", "N", "NN\u00d8", "N\u00d8", "\u00d8N\u00d8", "\u00d8", "\u00d8S\u00d8", "S\u00d8", "SS\u00d8", "S", "SSV", "SV", "VSV", "V", "VNV", "NV", "NNV", "VAR", "stille");
        put("nl_nl", "N", "NNO", "NO", "ONO", "O", "OZO", "ZO", "ZZO", "Z", "ZZW", "ZW", "WZW", "W", "WNW", "NW", "NNW", "variabele", "Kalm");
        put("os_os", "\u0426", "\u0426\u0426\u0421", "\u0426\u0421", "\u0421\u0426\u0421", "\u0421", "\u0421\u0425\u0421", "\u0425\u0421", "\u0425\u0425\u0421", "\u0425", "\u0425\u0425\u041d", "\u0425\u041d", "\u041d\u0425\u041d", "\u041d", "\u041d\u0426\u041d", "\u0426\u041d", "\u0426\u0426\u041d", "\u0410\u041b\u0425", "Calm");
        put("pl_pl", "p\u0142n.", "pn.-wsch.", "pn.-wsch.", "wsch.-pn.-wsch.", "wsch.", "wsch.-pd.-wsch.", "pd.-wsch.", "pd.-pd.-wsch.", "p\u0142d.", "pd.-pd.-zach.", "pd.-zach.", "zach.-pd.-zach.", "zach.", "zach.-pn.-zach.", "pn.-zach.", "pn.-pn.-zach.", "zmienny", "spokojnie");
        put("pt_br", "N", "NNE", "NE", "ENE", "E", "ESE", "SE", "SSE", "S", "SSW", "SW", "WSW", "W", "WNW", "NW", "NNW", "VAR", "Calmo");
        put("pt_pt", "N", "NNE", "NE", "ENE", "E", "ESE", "SE", "SSE", "S", "SSO", "SO", "OSO", "O", "ONO", "NO", "NNO", "VAR", "Calmo");
        put("ro_ro", "N", "NNE", "NE", "ENE", "E", "ESE", "SE", "SSE", "S", "SSV", "SV", "VSV", "V", "VNV", "NV", "NNV", "VAR", "calm");
        put("ru_ru", "\u0421", "\u0421\u0421\u0412", "\u0421\u0412", "\u0412\u0421\u0412", "\u0412", "\u0412\u042e\u0412", "\u042e\u0412", "\u042e\u042e\u0412", "\u042e", "\u042e\u042e\u0417", "\u042e\u0417", "\u0417\u042e\u0417", "\u0417", "\u0417\u0421\u0417", "\u0421\u0417", "\u0421\u0421\u0417", "\u043f\u0435\u0440\u0435\u043c.", "\u0441\u043f\u043e\u043a\u043e\u0439\u043d\u043e");
        put("si_lk", "N", "NNE", "NE", "ENE", "E", "ESE", "SE", "SSE", "S", "SSW", "SW", "WSW", "W", "WNW", "NW", "NNW", "VAR", "\u0dc1\u0dcf\u0db1\u0dca\u0dad");
        put("sk_sk", "S", "SSV", "SV", "VSV", "V", "VJV", "JV", "JJV", "J", "JJZ", "JZ", "ZJZ", "Z", "ZSZ", "SZ", "SSZ", "prem.", "bezvetrie");
        put("sl_si", "S", "SSV", "SV", "VSV", "V", "VJV", "JV", "JJV", "J", "JJZ", "JZ", "ZJZ", "Z", "ZSZ", "SZ", "SSZ", "VAR", "Mirno");
        put("sq_al", "V", "VVL", "VL", "LVL", "L", "LJL", "JL", "JJL", "J", "JJP", "JP", "PJP", "P", "PVP", "VP", "VVP", "VAR", "Qet\u00eb");
        put("sr_rs", "\u0421", "\u0421\u0421\u0418", "\u0421\u0418", "\u0418\u0421\u0418", "\u0418", "\u0418\u0408\u0418", "\u0408\u0418", "\u0408\u0408\u0418", "\u0408", "\u0408\u0408\u0417", "\u0408\u0417", "\u0417\u0408\u0417", "\u0417", "\u0417\u0421\u0417", "\u0421\u0417", "\u0421\u0421\u0417", "\u0412\u0410\u0420", "\u0411\u043b\u0430\u0433\u043e");
        put("sr_rs@latin", "S", "SSI", "SI", "ISI", "I", "IJI", "JI", "JJI", "J", "JJZ", "JZ", "ZJZ", "Z", "ZSZ", "SZ", "SSZ", "VAR", "Blago");
        put("sv_se", "N", "NNO", "NO", "ONO", "O", "OSO", "SO", "SSO", "S", "SSV", "SV", "VSV", "V", "VNV", "NV", "NNV", "VAR", "Lugnt");
        put("szl", "PN", "PNPNW", "PNW", "WPNW", "W", "WPDW", "PDW", "PDPDW", "PD", "PDPDZ", "PDZ", "ZPDZ", "Z", "ZPNZ", "PNZ", "PNPNZ", "zmiynny", "spokojnie");
        put("ta_in", "\u0bb5\u0b9f\u0b95\u0bcd\u0b95\u0bc1", "\u0bb5\u0b9f \u0bb5\u0b9f \u0b95\u0bbf\u0bb4\u0b95\u0bcd\u0b95\u0bc1", "\u0bb5\u0b9f \u0b95\u0bbf\u0bb4\u0b95\u0bcd\u0b95\u0bc1", "\u0b95\u0bbf\u0bb4 \u0bb5\u0b9f \u0b95\u0bbf\u0bb4\u0b95\u0bcd\u0b95\u0bc1", "\u0b95\u0bbf\u0bb4\u0b95\u0bcd\u0b95\u0bc1", "\u0b95\u0bbf\u0bb4 \u0ba4\u0bc6\u0ba9\u0bcd \u0b95\u0bbf\u0bb4\u0b95\u0bcd\u0b95\u0bc1", "\u0ba4\u0bc6\u0ba9\u0bcd \u0b95\u0bbf\u0bb4\u0b95\u0bcd\u0b95\u0bc1", "\u0ba4\u0bc6\u0ba9\u0bcd \u0ba4\u0bc6\u0ba9\u0bcd \u0b95\u0bbf\u0bb4\u0b95\u0bcd\u0b95\u0bc1", "\u0ba4\u0bc6\u0bb1\u0bcd\u0b95\u0bc1", "\u0ba4\u0bc6\u0ba9\u0bcd \u0ba4\u0bc6\u0ba9\u0bcd \u0bae\u0bc7\u0bb1\u0bcd\u0b95\u0bc1", "\u0ba4\u0bc6\u0ba9\u0bcd \u0bae\u0bc7\u0bb1\u0bcd\u0b95\u0bc1", "\u0bae\u0bc7\u0bb1\u0bcd \u0ba4\u0bc6\u0ba9\u0bcd \u0bae\u0bc7\u0bb1\u0bcd\u0b95\u0bc1", "\u0bae\u0bc7\u0bb1\u0bcd\u0b95\u0bc1", "\u0bae\u0bc7\u0bb1\u0bcd \u0bb5\u0b9f \u0bae\u0bc7\u0bb1\u0bcd\u0b95\u0bc1", "\u0bb5\u0b9f \u0bae\u0bc7\u0bb1\u0bcd\u0b95\u0bc1", "\u0bb5\u0b9f \u0bb5\u0b9f \u0bae\u0bc7\u0bb1\u0bcd\u0b95\u0bc1", "VAR", "\u0b85\u0bae\u0bc8\u0ba4\u0bbf");
        put("te_in", "\u0c09", "\u0c09\u0c24\u0c4d\u0c24\u0c30 \u0c08\u0c36\u0c3e\u0c28\u0c4d\u0c2f", "\u0c08\u0c36\u0c3e\u0c28\u0c4d\u0c2f", "\u0c24\u0c42\u0c30\u0c4d\u0c2a\u0c41 \u0c08\u0c36\u0c3e\u0c28\u0c4d\u0c2f", "\u0c24\u0c42", "\u0c24\u0c42\u0c30\u0c4d\u0c2a\u0c41 \u0c06\u0c17\u0c4d\u0c28\u0c47\u0c2f", "\u0c06\u0c17\u0c4d\u0c28\u0c47\u0c2f", "\u0c26\u0c15\u0c4d\u0c37\u0c3f\u0c23 \u0c06\u0c17\u0c4d\u0c28\u0c47\u0c2f", "\u0c26", "\u0c26\u0c15\u0c4d\u0c37\u0c3f\u0c23-\u0c28\u0c46\u0c56\u0c30\u0c41\u0c24\u0c3f", "\u0c28\u0c46\u0c56\u0c30\u0c41\u0c24\u0c3f", "\u0c2a\u0c36\u0c4d\u0c1a\u0c3f\u0c2e \u0c28\u0c46\u0c56\u0c30\u0c41\u0c24\u0c3f", "\u0c38\u0c30\u0c47", "\u0c2a\u0c36\u0c4d\u0c1a\u0c3f\u0c2e-\u0c35\u0c3e\u0c2f\u0c41\u0c35\u0c4d\u0c2f\u0c02\u0c17\u0c3e", "\u0c35\u0c3e\u0c2f\u0c41\u0c35\u0c4d\u0c2f", "\u0c09\u0c24\u0c4d\u0c24\u0c30-\u0c35\u0c3e\u0c2f\u0c41\u0c35\u0c4d\u0c2f", "VAR", "Calm");
        put("tg_tj", "\u0428", "NNE", "NE", "ENE", "E", "ESE", "SE", "SSE", "\u04b6", "SSW", "SW", "WSW", "\u0492", "WNW", "NW", "NNW", "VAR", "\u041e\u0440\u043e\u043c\u043e\u043d\u0430");
        put("th_th", "N", "NNE", "NE", "ENE", "E", "ESE", "SE", "SSE", "S", "SSW", "SW", "WSW", "W", "WNW", "NW", "NNW", "VAR", "\u0e40\u0e07\u0e35\u0e22\u0e1a\u0e2a\u0e07\u0e1a");
        put("tr_tr", "K", "KKD", "KD", "DKD", "D", "DGD", "GD", "GGD", "G", "GGB", "GB", "BGB", "B", "BKB", "KB", "KKB", "VAR", "Il\u0131k");
        put("uk_ua", "\u041f\u043d", "\u041f\u043d\u041f\u043d\u0421", "\u041f\u043d\u0421", "\u0421\u041f\u043d\u0421", "\u0421", "\u0421\u041f\u0434\u0421", "\u041f\u0434\u0421", "\u041f\u0434\u041f\u0434\u0421", "\u041f\u0434", "\u041f\u0434\u041f\u0434\u0417", "\u041f\u0434\u0417", "\u0417\u041f\u0434\u0417", "\u0417", "\u0417\u041f\u043d\u0417", "\u041f\u043d\u0417", "\u041f\u043d\u041f\u043d\u0417", "\u0417\u043c\u0456\u043d.", "\u0441\u043f\u043e\u043a\u0456\u0439\u043d\u043e");
        put("uz_uz", "N", "NNE", "NE", "ENE", "E", "ESE", "SE", "SSE", "S", "SSW", "SW", "WSW", "Ok", "WNW", "NW", "NNW", "O'ZGARUVCHAN", "Calm");
        put("vi_vn", "B\u1eafc", "B\u1eafc \u0110\u00f4ng B\u1eafc", "\u0110\u00f4ng B\u1eafc", "\u0110\u00f4ng \u0110\u00f4ng B\u1eafc", "\u0110\u00f4ng", "\u0110\u00f4ng \u0110\u00f4ng Nam", "\u0110\u00f4ng Nam", "Nam \u0110\u00f4ng Nam", "Nam", "Nam T\u00e2y Nam", "T\u00e2y Nam", "T\u00e2y T\u00e2y Nam", "T\u00e2y", "T\u00e2y T\u00e2y B\u1eafc", "T\u00e2y B\u1eafc", "B\u1eafc T\u00e2y B\u1eafc", "VAR", "L\u1eb7ng");
        put("zh_cn", "\u5317", "\u5317\u4e1c\u5317", "\u4e1c\u5317", "\u4e1c\u4e1c\u5317", "\u4e1c", "\u4e1c\u4e1c\u5357", "\u4e1c\u5357", "\u5357\u4e1c\u5357", "\u5357", "\u5357\u897f\u5357", "\u897f\u5357", "\u897f\u897f\u5357", "\u897f", "\u897f\u897f\u5317", "\u897f\u5317", "\u5317\u897f\u5317", "\u4e0d\u5b9a", "\u65e0\u98ce");
        put("zh_tw", "\u5317", "\u5317\u5317\u6771", "\u6771\u5317", "\u6771\u5317\u6771", "\u6771", "\u6771\u5357\u6771", "\u6771\u5357", "\u5357\u5357\u6771", "\u5357", "\u5357\u5357\u897f", "\u897f\u5357", "\u897f\u5357\u897f", "\u897f", "\u897f\u5317\u897f", "\u897f\u5317", "\u5317\u5317\u897f", "\u4e0d\u5b9a\u5411", "\u7121\u98a8");
    }
}
