package dev.chatfilter.chattag.core;

/**
 * Shared, single-pass user formatting grammar. Only ASCII codes are recognized.
 * Token output must never be rescanned: {@code &&a} is literal {@code &a}.
 * This class has no Minecraft, configuration, or UI length-policy dependencies.
 */
public final class FormatCodes {
    private FormatCodes() {}

    public enum Kind {
        LITERAL,
        FORMAT,
        DISCARDED_LEGACY_MARKER
    }

    /** consumed counts original UTF-16 units; literal runs must retain adjacent surrogate halves. */
    public record Token(Kind kind, int consumed, String literal, char code) {}

    /** Reads one token at an in-range offset; null and invalid offsets are rejected. */
    public static Token next(String input, int offset) {
        int length = input.length();
        if (offset < 0 || offset >= length) throw new IndexOutOfBoundsException(offset);
        char marker = input.charAt(offset);
        if (marker == '&' && offset + 1 < input.length() && input.charAt(offset + 1) == '&') {
            return new Token(Kind.LITERAL, 2, "&", (char) 0);
        }
        if (marker == '&' || marker == '\u00a7') {
            char code = offset + 1 < input.length() ? normalizeCode(input.charAt(offset + 1)) : 0;
            if (code != 0) return new Token(Kind.FORMAT, 2, "", code);
            // Preserve the old unknown/terminal section-sign behavior, but not for ampersands.
            if (marker == '\u00a7') return new Token(Kind.DISCARDED_LEGACY_MARKER, 1, "", (char) 0);
        }
        return new Token(Kind.LITERAL, 1, input.substring(offset, offset + 1), (char) 0);
    }

    /** ASCII 0-9/a-f/k-o/r, either ASCII case, normalized to lowercase; otherwise NUL. */
    public static char normalizeCode(char code) {
        if (code >= 'A' && code <= 'Z') code = (char) (code + ('a' - 'A'));
        return (code >= '0' && code <= '9') || (code >= 'a' && code <= 'f')
                || (code >= 'k' && code <= 'o') || code == 'r' ? code : 0;
    }

    public static boolean isColorOrReset(char code) {
        char normalized = normalizeCode(code);
        return (normalized >= '0' && normalized <= '9') || (normalized >= 'a' && normalized <= 'f') || normalized == 'r';
    }

    /** Empty, or exactly one complete color/reset token, never an escape or modifier. */
    public static boolean isValidNameColor(String input) {
        if (input == null) return false;
        if (input.isEmpty()) return true;
        if (input.length() != 2) return false;
        Token token = next(input, 0);
        return token.kind() == Kind.FORMAT && token.consumed() == input.length() && isColorOrReset(token.code());
    }

    /** No trimming. Deliberately NOT idempotent: stripping "&&a" once yields literal "&a". */
    public static String strip(String input) {
        var result = new StringBuilder(input.length());
        for (int offset = 0; offset < input.length();) {
            Token token = next(input, offset);
            if (token.kind() == Kind.LITERAL) result.append(token.literal());
            offset += token.consumed();
        }
        return result.toString();
    }

    public static boolean hasFormatting(String input) {
        for (int offset = 0, length = input.length(); offset < length;) {
            Token token = next(input, offset);
            if (token.kind() == Kind.FORMAT) return true;
            offset += token.consumed();
        }
        return false;
    }

    /**
     * Serialize the SAME token stream into editable & notation, protecting every literal &.
     * Preserves formatting events as well as visible text, is idempotent, never truncates.
     * Cannot guess whether an old legal &b was intended to be literal; write &&b for that.
     */
    public static String toEditable(String input) {
        var result = new StringBuilder(input.length());
        for (int offset = 0; offset < input.length();) {
            Token token = next(input, offset);
            switch (token.kind()) {
                case FORMAT -> result.append('&').append(token.code());
                case LITERAL -> {
                    if (token.literal().equals("&")) result.append("&&");
                    else result.append(token.literal());
                }
                case DISCARDED_LEGACY_MARKER -> { }
            }
            offset += token.consumed();
        }
        return result.toString();
    }
}
