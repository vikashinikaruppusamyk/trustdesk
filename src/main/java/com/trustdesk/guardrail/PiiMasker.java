package com.trustdesk.guardrail;

import java.util.regex.Pattern;

/** Masks contact details before text is sent to a model or stored in a trace. */
public final class PiiMasker {

    private static final Pattern EMAIL = Pattern.compile("[A-Za-z0-9._%+-]+@[A-Za-z0-9.-]+\\.[A-Za-z]{2,}");
    private static final Pattern PHONE = Pattern.compile("(?<!\\w)(\\+?\\d[\\d -]{8,}\\d)(?!\\w)");
    private static final Pattern CARD = Pattern.compile("\\b(?:\\d[ -]?){13,19}\\b");

    private PiiMasker() {}

    public static String mask(String text) {
        if (text == null) {
            return null;
        }
        String out = CARD.matcher(text).replaceAll("[card number removed]");
        out = EMAIL.matcher(out).replaceAll("[email]");
        return PHONE.matcher(out).replaceAll("[phone]");
    }
}
