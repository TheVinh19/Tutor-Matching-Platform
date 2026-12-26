package vn.giasu.ai.control;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Hides personal details before text reaches the model or the database. Order matters: an email may contain digits, an ID is longer than a phone. */
public final class PiiMasker {
    private static final Pattern EMAIL = Pattern.compile("[A-Za-z0-9._%+-]+@[A-Za-z0-9.-]+\\.[A-Za-z]{2,}");
    private static final Pattern CITIZEN_ID = Pattern.compile("(?<!\\d)\\d{12}(?!\\d)");
    private static final Pattern PHONE = Pattern.compile("(?<![\\w+])(?:\\+84|84|0)[ .-]{0,3}[1-9](?:[ .-]{0,3}\\d){8,9}(?!\\d)");
    private static final Pattern WRITTEN_PHONE = Pattern.compile("(?<![\\w+])\\+84[ .-]{0,3}[1-9](?:[ .-]{0,3}\\d){8,9}(?!\\d)");
    private static final Pattern LINK = Pattern.compile("(?i)\\b(?:(?:https?://|www\\.)\\S+|(?:[a-z0-9-]+\\.)+(?:com|vn|net|org|info|io|me|gle|ly)\\b(?:/\\S*)?)");
    /** An invoice, a transaction, an account: letters and digits in one long word. The code of an invoice may have no digit at all. */
    private static final Pattern CODE = Pattern.compile("(?i)\\b(?:[0-9a-f]{8}(?:-[0-9a-f]{4}){3}-[0-9a-f]{12}|lumi[0-9a-f]{10}|(?=[a-z]*\\d)(?=\\d*[a-z])[a-z0-9]{10,})\\b");
    /** Groups of digits with the same sign between them. */
    private static final Pattern NUMBER = Pattern.compile("(?<!\\d)\\d+(?:([ .-])\\d+(?:\\1\\d+)*)?");
    /** Written as money (12.000.000) or as a day (26-12-2026). */
    private static final Pattern MONEY_OR_DAY = Pattern.compile("\\d{1,3}(?:\\.\\d{3})+|\\d{1,2}([.-])\\d{1,2}\\1\\d{4}|\\d{4}-\\d{1,2}-\\d{1,2}");
    private static final int LONG = 8;
    private static final Pattern PLACEHOLDER = Pattern.compile("\\[(EMAIL|ID|PHONE|LINK|CODE|NUMBER|NAME)]");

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

    /**
     * For support conversations, which are about one person's account and money: links, codes and every number of eight digits or more go too, and the
     * name of the person who wrote, when it is known. Other people's names cannot be told from ordinary words and stay.
     */
    public static String maskSupport(String text, String authorName) {
        if (text == null) return null;
        String s = CODE.matcher(LINK.matcher(EMAIL.matcher(text).replaceAll("[EMAIL]")).replaceAll("[LINK]")).replaceAll("[CODE]");
        s = NUMBER.matcher(mask(s)).replaceAll(m -> {
            boolean hide = m.group().chars().filter(Character::isDigit).count() >= LONG && !MONEY_OR_DAY.matcher(m.group()).matches();
            return hide ? "[NUMBER]" : Matcher.quoteReplacement(m.group());
        });
        if (authorName == null || authorName.isBlank()) return s;
        return Pattern.compile("(?<![\\p{L}\\p{N}])" + Pattern.quote(authorName.strip()) + "(?![\\p{L}\\p{N}])", Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE)
                .matcher(s).replaceAll("[NAME]");
    }

    /** For searching: the placeholders' own words must not match an FAQ entry. */
    public static String withoutPlaceholders(String masked) { return PLACEHOLDER.matcher(masked).replaceAll(" "); }
}
