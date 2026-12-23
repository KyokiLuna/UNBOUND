package dev.kyoki.unbound.spatial;

import java.util.HexFormat;
import java.util.regex.Pattern;

/** Keep native SNBT readable across the NUL-terminated clipboard, UTF-8 and chat normalization. */
final class InspectionText {
    private static final Pattern ACTION = Pattern.compile(
            "(?:setblock ~ ~ ~ [^\\s].*|summon [a-z0-9_.-]++:[a-z0-9_./-]++ ~ ~ ~(?: \\{.*\\})?)");
    private InspectionText() { }

    static String encode(String nativeAction) {
        String argument = convert(nativeAction, false);
        requireInspection(argument);
        return argument;
    }

    static String decode(String argument) {
        requireInspection(argument);
        return convert(argument, true);
    }

    private static void requireInspection(String argument) {
        if (!ACTION.matcher(argument).matches()) throw new IllegalArgumentException("Invalid inspection action");
    }

    private static boolean needsEscape(char c, boolean afterSpace) {
        if (c == ' ') return afterSpace;
        return Character.isISOControl(c) || Character.isSpaceChar(c) || Character.isSurrogate(c) || c == '\u00a7';
    }

    // SNBT already quotes literal backslashes. Consume its escape pairs whole, so a literal
    // backslash followed by u and four digits can never turn into a different value.
    private static String convert(String text, boolean reading) {
        StringBuilder out = null;
        int start = 0;
        char quote = 0;
        boolean afterSpace = false;
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            if (i + 1 < text.length() && Character.isSurrogatePair(c, text.charAt(i + 1))) {
                i++;
                afterSpace = false;
                continue;
            }
            if (c == '\\') {
                if (quote == 0) throw new IllegalArgumentException("Escape outside inspection string");
                if (i + 1 == text.length()) throw new IllegalArgumentException("Incomplete SNBT escape");
                char next = text.charAt(i + 1);
                if (next == '\\' || next == quote) {
                    i++;
                    afterSpace = false;
                    continue;
                }
                if (!reading || next != 'u' || text.length() - i < 6)
                    throw new IllegalArgumentException("Invalid SNBT escape");
                c = (char) HexFormat.fromHexDigits(text, i + 2, i + 6);
                // Escapes may only restore filtered characters inside strings. Never decode
                // a quote, backslash, command verb, identifier or position.
                if (!needsEscape(c, afterSpace)) throw new IllegalArgumentException("Unexpected inspection escape");
                if (out == null) out = new StringBuilder(text.length());
                out.append(text, start, i).append(c);
                start = i + 6;
                i += 5;
            } else if (needsEscape(c, afterSpace)) {
                if (reading || quote == 0) throw new IllegalArgumentException("Unsafe inspection character");
                if (out == null) out = new StringBuilder(text.length());
                out.append(text, start, i).append("\\u").append(HexFormat.of().toHexDigits(c));
                start = i + 1;
            } else if (quote == 0 && (c == '"' || c == '\'')) {
                quote = c;
            } else if (c == quote) {
                quote = 0;
            }
            afterSpace = c == ' ';
        }
        if (quote != 0) throw new IllegalArgumentException("Incomplete inspection string");
        return out == null ? text : out.append(text, start, text.length()).toString();
    }
}
