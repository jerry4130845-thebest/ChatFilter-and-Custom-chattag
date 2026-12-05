package dev.chatfilter.chattag.client;

import dev.chatfilter.chattag.core.FormatCodes;
import net.minecraft.client.gui.Font;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.network.chat.Style;
import net.minecraft.network.chat.contents.PlainTextContents;
import net.minecraft.util.FormattedCharSequence;

/** Display copies only; never use these components as the stored or edited value. */
public final class SurfaceText {
    private SurfaceText() {}

    public static Component render(Component source) {
        return render(source, 0);
    }

    private static Component render(Component source, int depth) {
        if (depth >= 32) return source;
        MutableComponent copy = null;
        if (source.getContents() instanceof PlainTextContents literal && hasAmpersandSyntax(literal.text())) {
            // A node's own codes must not change the style inherited by its original siblings.
            copy = Component.empty().setStyle(source.getStyle());
            copy.append(LegacyText.render(literal.text(), source.getStyle()));
        }
        var siblings = source.getSiblings();
        for (int i = 0; i < siblings.size(); i++) {
            Component child = siblings.get(i);
            Component rendered = render(child, depth + 1);
            if (copy == null && child != rendered) {
                copy = source.plainCopy().setStyle(source.getStyle());
                for (int j = 0; j < i; j++) copy.append(siblings.get(j));
            }
            if (copy != null) copy.append(rendered);
        }
        return copy == null ? source : copy;
    }

    private static boolean hasAmpersandSyntax(String raw) {
        // Leave existing vanilla section-sign formatting alone rather than interpreting it twice.
        if (raw.indexOf('§') >= 0) return false;
        for (int i = raw.indexOf('&'); i >= 0 && i + 1 < raw.length(); i = raw.indexOf('&', i + 1)) {
            char next = raw.charAt(i + 1);
            if (next == '&' || FormatCodes.normalizeCode(next) != 0) return true;
        }
        return false;
    }

    public static FormattedCharSequence preview(Font font, String raw, int maxWidth) {
        if (!hasAmpersandSyntax(raw)) return FormattedCharSequence.EMPTY;
        var lines = font.split(LegacyText.render(raw, Style.EMPTY), maxWidth);
        return lines.isEmpty() ? FormattedCharSequence.EMPTY : lines.getFirst();
    }
}
