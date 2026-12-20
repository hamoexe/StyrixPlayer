package com.hamo.styrixplayer.ui;

import android.text.SpannableString;
import android.text.TextPaint;
import android.text.style.CharacterStyle;

import java.text.Normalizer;
import java.util.ArrayList;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Marks only the name of God (God / Allah and their forms in other languages; not "Lord" or other titles) in lyrics, in many languages and in any style of writing (fancy letters,
 * spaced out letters), so it is drawn with a line through it and dimmed. Only the look of the text
 * changes: letters, positions and timings stay exactly the same.
 */
final class NameCover {
    private NameCover() {
    }

    private static final String M = "\\u064B-\\u065F\\u0670\\u0640";                 // Arabic diacritics and tatweel
    private static final String LAH = "[اأإٱ][" + M + "]*ل[" + M + "]*ل[" + M + "]*[هەھة]";
    // between spaced-out letters: "G O D", "G.O.D", "g-o-d", "G_O_D"
    private static final String SEP = "[\\s.\\-_*·•]{0,2}";

    private static final String[] WORDS = {
            // English and other Latin-script languages
            "god", "g" + SEP + "o" + SEP + "d", "allah", "a" + SEP + "l" + SEP + "l" + SEP + "a" + SEP + "h",
            "dios", "deus", "dieu", "dio", "gott", "gud", "gudi", "bóg", "bůh", "tanrı", "tanri",
            "tuhan", "mungu", "jumala", "isten", "dumnezeu", "bóh", "khuda", "xuda",
            "yahweh", "jehovah",
            // Arabic, Kurdish, Persian, Urdu
            "[وبتفكلس]?" + LAH,
            "لله",
            "خودا", "خوا", "خدا", "خُدا", "ئەللا[هە]?", "ئاللا[هە]?", "یەزدان", "یزدان",
            // Russian, Greek, Hebrew
            "бог", "боже", "θεός", "θεέ", "θεο[ύυ]", "אלוהים", "אלוהי", "אלוה", "יהוה",
            // Hindi, Bengali, Korean
            "ईश्वर", "भगवान", "खुदा", "ख़ुदा", "अल्लाह", "ঈশ্বর", "আল্লাহ", "하나님", "하느님",
    };
    private static final Pattern WORD;
    private static final Pattern HAN;

    static {
        final StringBuilder sb = new StringBuilder();
        for (String w : WORDS) {
            if (sb.length() > 0) sb.append('|');
            sb.append("(?:").append(w).append(')');
        }
        WORD = Pattern.compile("(?<![\\p{L}\\p{M}])(?:" + sb + ")[" + M + "]*(?![\\p{L}\\p{M}])",
                Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE);
        // Chinese / Japanese have no spaces: match these only as a whole run of their own
        HAN = Pattern.compile("(?<![\\p{IsHan}])(?:上帝|真主|天主)(?![\\p{IsHan}])");
    }

    private static final class Cover extends CharacterStyle {
        @Override
        public void updateDrawState(TextPaint tp) {
            tp.setStrikeThruText(true);
            tp.setAlpha(Math.round(tp.getAlpha() * 0.5f));
        }
    }

    /** Marked ranges {start, end} in the original text. */
    static ArrayList<int[]> ranges(String text) {
        final ArrayList<int[]> out = new ArrayList<>();
        if (text == null || text.isEmpty()) return out;
        // Look at a plain-letters copy of the text: 𝓖𝓞𝓓, 𝔾𝕆𝔻, ＧＯＤ, ﷲ and friends become G O D / الله. For
        // every letter of the copy remember where it came from in the original.
        final StringBuilder norm = new StringBuilder(text.length());
        final int[] from = new int[text.length() * 4 + 4];
        final int[] to = new int[from.length];
        for (int i = 0; i < text.length(); ) {
            final int cp = text.codePointAt(i);
            final int n = Character.charCount(cp);
            final boolean invisible = (cp >= 0x200B && cp <= 0x200F) || cp == 0x2060 || cp == 0xFEFF || cp == 0x00AD;
            final boolean combining = (cp >= 0x0300 && cp <= 0x036F) || (cp >= 0x20D0 && cp <= 0x20FF);
            if (invisible || combining) {
                if (norm.length() > 0) to[norm.length() - 1] = i + n;   // belongs to the letter before it
                i += n;
                continue;
            }
            final String f = n == 1 && cp < 0x80 ? String.valueOf((char) cp)
                    : Normalizer.normalize(new String(Character.toChars(cp)), Normalizer.Form.NFKC);
            for (int k = 0; k < f.length() && norm.length() < from.length; k++) {
                from[norm.length()] = i;
                to[norm.length()] = i + n;
                norm.append(f.charAt(k));
            }
            i += n;
        }
        final String s = norm.toString();
        for (Pattern p : new Pattern[]{WORD, HAN}) {
            final Matcher m = p.matcher(s);
            while (m.find()) {
                if (m.end() <= m.start()) continue;
                out.add(new int[]{from[m.start()], to[m.end() - 1]});
            }
        }
        return out;
    }

    /** The text itself when there is nothing to mark, else the same text with the name marked. */
    static CharSequence apply(String text) {
        final ArrayList<int[]> r = ranges(text);
        if (r.isEmpty()) return text;
        final SpannableString out = new SpannableString(text);
        for (int[] x : r) out.setSpan(new Cover(), x[0], x[1], SpannableString.SPAN_EXCLUSIVE_EXCLUSIVE);
        return out;
    }
}
