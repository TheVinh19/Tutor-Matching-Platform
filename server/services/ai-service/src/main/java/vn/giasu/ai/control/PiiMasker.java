package vn.giasu.ai.control;

import java.util.regex.Pattern;

/** Hides personal details before text reaches the model or the database. Order matters: an email may contain digits, an ID is longer than a phone. */
public final class PiiMasker {
    private static final Pattern EMAIL = Pattern.compile("[A-Za-z0-9._%+-]+@[A-Za-z0-9.-]+\\.[A-Za-z]{2,}");
    private static final Pattern CITIZEN_ID = Pattern.compile("(?<!\\d)\\d{12}(?!\\d)");
    private static final Pattern PHONE = Pattern.compile("(?<![\\w+])(?:\\+84|84|0)[ .-]{0,3}[1-9](?:[ .-]{0,3}\\d){8,9}(?!\\d)");
    private static final Pattern WRITTEN_PHONE = Pattern.compile("(?<![\\w+])\\+84[ .-]{0,3}[1-9](?:[ .-]{0,3}\\d){8,9}(?!\\d)");
    private static final Pattern PLACEHOLDER = Pattern.compile("\\[(EMAIL|ID|PHONE)]");

    private PiiMasker() {}

    public static String mask(String text) {
        if (text == null) return null;
        String s = EMAIL.matcher(text).replaceAll("[EMAIL]");
        s = CITIZEN_ID.matcher(s).replaceAll("[ID]");
        return PHONE.matcher(s).replaceAll("[PHONE]");
    }

    /** For exam questions: long numbers belong to the exercise, so only emails and numbers written with +84 are hidden. */
    public static String maskQuestion(String text) {
        return text == null ? null : WRITTEN_PHONE.matcher(EMAIL.matcher(text).replaceAll("[EMAIL]")).replaceAll("[PHONE]");
    }

    /** For searching: the placeholders' own words must not match an FAQ entry. */
    public static String withoutPlaceholders(String masked) { return PLACEHOLDER.matcher(masked).replaceAll(" "); }
}
