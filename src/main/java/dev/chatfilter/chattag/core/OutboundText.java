package dev.chatfilter.chattag.core;

public final class OutboundText {
    private OutboundText() {}

    public static String strip(String text) {
        return FormatCodes.strip(text);
    }

    public static String chat(String text) {
        String clean = strip(text);
        return clean.isBlank() ? "" : clean;
    }

    /** The command argument has already been routed and does not include its initial slash. */
    public static String command(String text) {
        String clean = strip(text);
        return clean.isBlank() ? "" : clean;
    }

}
