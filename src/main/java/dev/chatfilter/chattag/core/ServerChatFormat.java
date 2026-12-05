package dev.chatfilter.chattag.core;

import java.net.IDN;
import java.net.URI;
import java.util.Locale;
import java.util.Objects;
import java.util.UUID;
import java.util.function.IntSupplier;

/** One explicitly enabled, address-scoped HUD layout. This is not sender authentication. */
public final class ServerChatFormat {
    public static final int MAX_ADDRESS = 260;
    public static final int MAX_TEMPLATE = 256;
    public static final int MAX_ALIAS = 64;
    public static final String RANK_EXAMPLE = "[{rank}] {name}: {message}";
    private static final int DEFAULT_PORT = 25565;
    private final String address;
    private final String template;
    private final String alias;
    private final String searchName;
    private final String matchedName;
    private final UUID matchOwner;
    private final boolean looseSelfAuthor;
    private final Layout layout;
    private final boolean autoLayout;
    private final String autoLoginName;
    private final String selfDisplayName; // null = legacy behavior; empty = compatibility without text self decoration.
    private final AutoGgSettings autoGg;

    public ServerChatFormat(String address, String template, String alias) {
        this(address, template, alias, "", "", null);
    }

    public ServerChatFormat(String address, String template, String alias, String searchName, String matchedName, UUID matchOwner) {
        this(address, template, alias, searchName, matchedName, matchOwner, false);
    }

    public ServerChatFormat(String address, String template, String alias, String searchName, String matchedName,
                            UUID matchOwner, boolean looseSelfAuthor) {
        this(address, template, alias, searchName, matchedName, matchOwner, looseSelfAuthor, false, "");
    }

    /** v6: legacy fields remain stored, but never gate the automatic runtime branch. */
    public ServerChatFormat(String address, String template, String alias, String searchName, String matchedName,
                            UUID matchOwner, boolean looseSelfAuthor, boolean autoLayout, String autoLoginName) {
        this(address, template, alias, searchName, matchedName, matchOwner, looseSelfAuthor, autoLayout, autoLoginName, null);
    }

    public ServerChatFormat(String address, String template, String alias, String searchName, String matchedName,
                            UUID matchOwner, boolean looseSelfAuthor, boolean autoLayout, String autoLoginName,
                            String selfDisplayName) {
        this(address, template, alias, searchName, matchedName, matchOwner, looseSelfAuthor, autoLayout, autoLoginName,
                selfDisplayName, AutoGgSettings.DEFAULTS);
    }

    public ServerChatFormat(String address, String template, String alias, String searchName, String matchedName,
                            UUID matchOwner, boolean looseSelfAuthor, boolean autoLayout, String autoLoginName,
                            String selfDisplayName, AutoGgSettings autoGg) {
        this.autoGg = Objects.requireNonNull(autoGg);
        if (selfDisplayName != null && !validSelfDisplayName(selfDisplayName))
            throw new IllegalArgumentException("invalid self display name");
        this.selfDisplayName = selfDisplayName;
        if (autoLoginName == null || (!autoLoginName.isEmpty() && !Settings.isAccountName(autoLoginName)))
            throw new IllegalArgumentException("invalid automatic login name");
        this.autoLayout = autoLayout;
        this.autoLoginName = autoLoginName;
        this.address = addressKey(address);
        if (this.address == null) throw new IllegalArgumentException("invalid server address");
        if (alias == null || (!alias.isEmpty() && !slotText(alias, MAX_ALIAS))) {
            throw new IllegalArgumentException("invalid display alias");
        }
        this.template = template;
        this.alias = alias;
        if (autoLayout && (template == null || template.length() > MAX_TEMPLATE
                || template.codePoints().anyMatch(ServerChatFormat::badText)
                || searchName == null || searchName.length() > MAX_ALIAS
                || matchedName == null || matchedName.length() > MAX_ALIAS
                || searchName.codePoints().anyMatch(ServerChatFormat::badText)
                || matchedName.codePoints().anyMatch(ServerChatFormat::badText)))
            throw new IllegalArgumentException("invalid dormant server fields");
        this.layout = Layout.parse(autoLayout ? "{name}: {message}" : template);
        if (!autoLayout && ((!alias.isEmpty() && !acceptsName(alias)) || searchName == null
                || (!searchName.isEmpty() && !validSearchName(searchName)) || matchedName == null
                || (matchOwner == null ? !matchedName.isEmpty()
                        : searchName.isEmpty() || !acceptsName(matchedName)))) {
            throw new IllegalArgumentException("invalid server name match");
        }
        this.searchName = searchName;
        this.matchedName = matchedName;
        this.matchOwner = matchOwner;
        this.looseSelfAuthor = looseSelfAuthor;
    }

    public String address() { return address; }
    public String template() { return template; }
    public String alias() { return alias; }
    public String searchName() { return searchName; }
    public String matchedName() { return matchedName; }
    public UUID matchOwner() { return matchOwner; }
    /** Explicit per-address opt-in; matching behavior is supplied by the client layer. */
    public boolean looseSelfAuthor() { return looseSelfAuthor; }
    public boolean autoLayout() { return autoLayout; }
    public String autoLoginName() { return autoLoginName; }
    public String selfDisplayName() { return selfDisplayName; }
    public AutoGgSettings autoGg() { return autoGg; }

    /** A single complete visible line; only that line, never the pasted sample, is saved. */
    public record AutoGgSettings(boolean enabled, String triggerLine, int delaySeconds) {
        public static final int MAX_TRIGGER_LENGTH = 256;
        public static final int MAX_DELAY = 30;
        public static final AutoGgSettings DEFAULTS = new AutoGgSettings(false, "", 2);

        public AutoGgSettings {
            if (triggerLine == null || triggerLine.codePoints().anyMatch(AutoGgSettings::invalidTriggerCharacter))
                throw new IllegalArgumentException("invalid Auto GG trigger line");
            triggerLine = triggerLine.strip();
            if (triggerLine.length() > MAX_TRIGGER_LENGTH || (enabled && triggerLine.codePoints().allMatch(ServerChatFormat::space)))
                throw new IllegalArgumentException("invalid Auto GG trigger line");
            if (delaySeconds < 0 || delaySeconds > MAX_DELAY) throw new IllegalArgumentException("invalid Auto GG delay");
        }

        public static boolean validTriggerLine(String line) {
            return line != null && !line.codePoints().anyMatch(AutoGgSettings::invalidTriggerCharacter)
                    && line.strip().length() <= MAX_TRIGGER_LENGTH && !line.codePoints().allMatch(ServerChatFormat::space);
        }

        private static boolean invalidTriggerCharacter(int c) {
            return Character.isISOControl(c) || c == 0x2028 || c == 0x2029 || c == '§'
                    || Character.getType(c) == Character.SURROGATE;
        }
    }

    public static boolean validSelfDisplayName(String name) {
        return name != null && (name.isEmpty() || slotText(name, MAX_ALIAS));
    }
    public boolean hasRank() { return layout.afterRank != null; }
    public boolean acceptsName(String name) { return autoLayout ? Settings.isAccountName(name) : slotText(name, MAX_ALIAS) && !name.contains(layout.afterName.mark()); }

    public static boolean validSearchName(String name) {
        return name != null && slotText(name, MAX_ALIAS) && name.codePoints().allMatch(ServerChatFormat::nameChar);
    }

    @Override
    public boolean equals(Object other) {
        return other instanceof ServerChatFormat f && address.equals(f.address)
                && template.equals(f.template) && alias.equals(f.alias) && searchName.equals(f.searchName)
                && matchedName.equals(f.matchedName) && Objects.equals(matchOwner, f.matchOwner)
                && looseSelfAuthor == f.looseSelfAuthor && autoLayout == f.autoLayout && autoLoginName.equals(f.autoLoginName)
                && Objects.equals(selfDisplayName, f.selfDisplayName) && autoGg.equals(f.autoGg);
    }

    @Override
    public int hashCode() {
        return Objects.hash(address, template, alias, searchName, matchedName, matchOwner, looseSelfAuthor,
                autoLayout, autoLoginName, selfDisplayName, autoGg);
    }

    /** A local syntactic key, not a resolved address. In particular, no DNS/SRV or endpoint aliases. */
    public static String addressKey(String input) {
        if (input == null || input.isEmpty() || input.length() > MAX_ADDRESS
                || input.codePoints().anyMatch(c -> space(c) || badText(c))) return null;
        int port = DEFAULT_PORT;
        String host;
        String portText = null;
        boolean ipv6;
        if (input.charAt(0) == '[') {
            int close = input.indexOf(']');
            if (close < 0) return null;
            host = input.substring(1, close);
            ipv6 = true;
            if (close + 1 < input.length()) {
                if (input.charAt(close + 1) != ':') return null;
                portText = input.substring(close + 2);
            }
        } else {
            int colon = input.indexOf(':');
            ipv6 = colon >= 0 && colon != input.lastIndexOf(':');
            if (colon >= 0 && !ipv6) {
                host = input.substring(0, colon);
                portText = input.substring(colon + 1);
            } else host = input;
        }
        if (portText != null) {
            if (portText.isEmpty() || portText.length() > 5) return null;
            port = decimal(portText, 0, portText.length());
            if (port < 1 || port > 65535) return null;
        }
        if (host.isEmpty()) return null;
        try {
            if (ipv6) {
                // URI validates bracketed numeric IPv6 without consulting the network. Reject scope IDs.
                if (host.indexOf(':') < 0 || !host.chars().allMatch(c -> c == ':' || c == '.'
                        || (c >= '0' && c <= '9') || (c >= 'a' && c <= 'f') || (c >= 'A' && c <= 'F'))) return null;
                URI.create("http://[" + host + "]");
                host = "[" + host.toLowerCase(Locale.ROOT) + "]";
            } else {
                host = IDN.toASCII(host, IDN.USE_STD3_ASCII_RULES).toLowerCase(Locale.ROOT);
                int hostLength = host.endsWith(".") ? host.length() - 1 : host.length();
                if (hostLength < 1 || hostLength > 253) return null;
                if (host.chars().allMatch(c -> c == '.' || (c >= '0' && c <= '9')) && !ipv4(host)) return null;
            }
        } catch (IllegalArgumentException e) {
            return null;
        }
        return port == DEFAULT_PORT ? host : host + ':' + port;
    }

    private static boolean ipv4(String host) {
        int start = 0;
        for (int part = 0; part < 4; part++) {
            int dot = host.indexOf('.', start);
            if ((part == 3) != (dot < 0)) return false;
            int end = dot < 0 ? host.length() : dot;
            if (end == start || end - start > 3 || (end - start > 1 && host.charAt(start) == '0')
                    || decimal(host, start, end) > 255) return false;
            start = end + 1;
        }
        return true;
    }

    private static int decimal(String text, int start, int end) {
        int n = 0;
        for (int i = start; i < end; i++) {
            int d = text.charAt(i) - '0';
            if (d < 0 || d > 9) return -1;
            n = n * 10 + d;
        }
        return n;
    }

    /** UTF-16 offsets into the original rendered text. This method never searches the body for a name. */
    public record Author(int start, int end, int messageStart) {}

    public Author match(String line, String loginName) {
        return matchName(line, alias.isEmpty() ? loginName : alias);
    }

    public Author matchName(String line, String expected) {
        if (expected == null || !acceptsName(expected)) return null;
        var author = parseAuthor(line);
        return author != null && author.end - author.start == expected.length()
                && line.startsWith(expected, author.start) ? author : null;
    }

    public Author parseAuthor(String line) {
        var points = line.codePoints().iterator();
        return parseAuthor(() -> points.hasNext() ? points.nextInt() : -1);
    }

    /** Pulls only the heading through the first exact name fence, never the body of a valid line. */
    public Author parseAuthor(IntSupplier next) {
        if (autoLayout) {
            AutoHeading heading = automatic(next);
            return heading == null ? null : heading.author();
        }
        if (!consume(next, layout.open, 0)) return null;
        int start = layout.open.length();
        if (layout.afterRank != null) {
            String rank = layout.afterRank.read(next);
            if (rank == null || (!layout.rankOpen.equals(layout.afterRank.mark) && rank.contains(layout.rankOpen))) return null;
            start += rank.length() + layout.afterRank.literal.length();
        }
        String name = layout.afterName.read(next);
        if (name == null) return null;
        int end = start + name.length();
        return new Author(start, end, end + layout.afterName.literal.length());
    }

    /** Projects a complete display heading through the configured layout, without inventing a rank. */
    public String nameInTitle(String title) {
        if (autoLayout) {
            AutoHeading heading = autoTitle(title);
            return heading == null ? null : title.substring(heading.nameStart(), heading.nameEnd());
        }
        String line = title + layout.afterName.literal;
        var author = parseAuthor(line);
        return author != null && author.messageStart == line.length() ? title.substring(author.start, author.end) : null;
    }

    public String authorTitle(String head, Author author) {
        if (autoLayout) return head.substring(0, author.end()).strip();
        int start = hasRank() ? layout.open.lastIndexOf(layout.rankOpen)
                : layout.open.codePoints().anyMatch(Character::isLetterOrDigit) ? 0 : author.start;
        return head.substring(start, author.end).strip();
    }

    /** Original UTF-16 ranges; outer syntax is not a server title. */
    public record AutoHeading(int headStart, int headEnd, int nameStart, int nameEnd, int messageStart,
                              boolean bedwars) {
        public Author author() { return new Author(nameStart, nameEnd, messageStart); }
    }

    public static AutoHeading automatic(String line) {
        if (line == null) return null;
        var points = line.codePoints().iterator();
        return automatic(() -> points.hasNext() ? points.nextInt() : -1);
    }

    /** One grammar choice, one first delimiter; at most one ASCII space after a colon. */
    public static AutoHeading automatic(IntSupplier next) { return automatic(next, null); }

    public static AutoHeading automatic(IntSupplier next, String selfDisplayName) {
        int first = next.getAsInt();
        if (first < 0) return null;
        boolean angle = first == '<';
        var head = new StringBuilder();
        int cp = angle ? next.getAsInt() : first;
        while (cp >= 0 && !(angle ? cp == '>' : cp == ':' || cp == '：')) {
            if (badText(cp) || head.length() + Character.charCount(cp) > MAX_ALIAS) return null;
            head.appendCodePoint(cp);
            cp = next.getAsInt();
        }
        if (cp < 0) return null;
        int after = next.getAsInt();
        if (angle && after != ' ') return null;
        int offset = angle ? 1 : 0;
        int message = offset + head.length() + 1 + (after == ' ' ? 1 : 0);
        String text = head.toString();
        AutoHeading title = autoTitle(text, selfDisplayName);
        if (title == null && selfDisplayName != null && !angle) title = bareRankTitle(text, selfDisplayName);
        return title == null ? null : new AutoHeading(offset, offset + head.length(),
                offset + title.nameStart(), offset + title.nameEnd(), message, title.bedwars());
    }

    /** A single bare badge in compatible colon chat; keep its original span outside the name. */
    private static AutoHeading bareRankTitle(String head, String selfDisplayName) {
        int space = head.indexOf(' ');
        if (space <= 0 || !head.substring(0, space).matches("[A-Z][A-Z0-9+_-]*")) return null;
        int start = space + 1;
        while (start < head.length() && head.charAt(start) == ' ') start++;
        var player = autoTitle(head.substring(start), selfDisplayName);
        if (player == null || player.nameStart() != 0) return null;
        return new AutoHeading(0, head.length(), start, start + player.nameEnd(), -1, false);
    }

    /** Titles: explicit nonnested [] / () / {} pairs, ASCII-space separated. */
    public static AutoHeading autoTitle(String head) { return autoTitle(head, null); }

    public static AutoHeading autoTitle(String head, String selfDisplayName) {
        if (head == null || head.isEmpty() || head.length() > MAX_ALIAS
                || head.codePoints().anyMatch(ServerChatFormat::badText)) return null;
        int end = head.length();
        while (end > 0 && head.charAt(end - 1) == ' ') end--;
        int at = 0;
        boolean bedwars = false;
        if (end > 8 && asciiPrefix(head, "bedwars") && head.charAt(7) == ' ') {
            at = 8;
            while (at < end && head.charAt(at) == ' ') at++;
            int digits = at;
            while (at < end && head.charAt(at) >= '0' && head.charAt(at) <= '9') at++;
            if (at == digits || at + 1 >= end || head.charAt(at++) != '赢'
                    || (head.charAt(at) != '!' && head.charAt(at) != '！')) return null;
            at++;
            while (at < end && head.charAt(at) == ' ') at++;
            bedwars = true;
        } else {
            while (at < end && closeBracket(head.charAt(at)) != 0) {
                at = titleEnd(head, at, end);
                if (at < 0 || at == end || head.charAt(at) != ' ') return null;
                while (at < end && head.charAt(at) == ' ') at++;
            }
        }
        int start = at;
        if (selfDisplayName == null) {
            while (at < end && accountChar(head.charAt(at))) at++;
            if (!Settings.isAccountName(head.substring(start, at))) return null;
        } else if (!selfDisplayName.isEmpty() && selfDisplayName.length() <= end - at
                && head.startsWith(selfDisplayName, at)
                && (at + selfDisplayName.length() == end || head.charAt(at + selfDisplayName.length()) == ' ')
                && selfDisplayName.chars().noneMatch(c -> "[](){}<>:：".indexOf(c) >= 0)) {
            at += selfDisplayName.length();
        } else {
            while (at < end && nameChar(head.codePointAt(at))) at += Character.charCount(head.codePointAt(at));
            if (at == start) return null;
        }
        int nameEnd = at;
        while (at < end) {
            if (head.charAt(at) != ' ') return null;
            while (at < end && head.charAt(at) == ' ') at++;
            if (at == end) break;
            at = titleEnd(head, at, end);
            if (at < 0) return null;
        }
        if (selfDisplayName != null) {
            // An exact repeat in a title is ambiguous; a similar name or a larger title is not a match.
            String name = head.substring(start, nameEnd);
            for (int i = 0; i < end; i++) {
                if (i == start) { i = nameEnd - 1; continue; }
                if (closeBracket(head.charAt(i)) == 0) continue;
                int close = titleEnd(head, i, end);
                if (close < 0) return null;
                String title = head.substring(i + 1, close - 1).strip();
                if (title.equals(name) || (Settings.isAccountName(name) && title.equalsIgnoreCase(name))) return null;
                i = close - 1;
            }
        }
        return new AutoHeading(0, head.length(), start, nameEnd, -1, bedwars);
    }

    private static boolean asciiPrefix(String text, String lower) {
        if (text.length() < lower.length()) return false;
        for (int i = 0; i < lower.length(); i++) {
            char c = text.charAt(i);
            if (c >= 'A' && c <= 'Z') c += 'a' - 'A';
            if (c != lower.charAt(i)) return false;
        }
        return true;
    }

    private static boolean nameChar(int cp) {
        return Character.isLetter(cp) || switch (Character.getType(cp)) {
            case Character.DECIMAL_DIGIT_NUMBER, Character.LETTER_NUMBER, Character.OTHER_NUMBER,
                    Character.NON_SPACING_MARK, Character.COMBINING_SPACING_MARK, Character.ENCLOSING_MARK,
                    Character.CONNECTOR_PUNCTUATION -> true;
            default -> false;
        };
    }

    private static boolean accountChar(char c) {
        return c >= 'a' && c <= 'z' || c >= 'A' && c <= 'Z' || c >= '0' && c <= '9' || c == '_';
    }

    private static char closeBracket(char c) { return switch (c) { case '[' -> ']'; case '(' -> ')'; case '{' -> '}'; default -> 0; }; }

    private static int titleEnd(String text, int at, int end) {
        char close = closeBracket(text.charAt(at));
        if (close == 0) return -1;
        int from = ++at;
        while (at < end && text.charAt(at) != close) {
            char c = text.charAt(at++);
            if (closeBracket(c) != 0 || c == ']' || c == ')' || c == '}' || c == ':' || c == '：'
                    || c == '<' || c == '>') return -1;
        }
        return at == from || at == end ? -1 : at + 1;
    }

    private static boolean consume(IntSupplier next, String literal, int start) {
        for (int i = start; i < literal.length();) {
            int cp = literal.codePointAt(i);
            if (next.getAsInt() != cp) return false;
            i += Character.charCount(cp);
        }
        return true;
    }

    private static boolean slotText(String text, int max) {
        return !text.isEmpty() && text.length() <= max && !space(text.codePointAt(0))
                && !space(text.codePointBefore(text.length())) && !text.codePoints().anyMatch(ServerChatFormat::badText);
    }

    private static boolean badText(int c) {
        return c == '§' || c == 0x2028 || c == 0x2029 || Character.isISOControl(c)
                || Character.getType(c) == Character.SURROGATE || Character.getType(c) == Character.FORMAT;
    }

    private static boolean space(int c) { return Character.isWhitespace(c) || Character.isSpaceChar(c); }

    private static boolean punctuation(int c) {
        return switch (Character.getType(c)) {
            case Character.START_PUNCTUATION, Character.END_PUNCTUATION, Character.OTHER_PUNCTUATION,
                    Character.INITIAL_QUOTE_PUNCTUATION, Character.FINAL_QUOTE_PUNCTUATION,
                    Character.DASH_PUNCTUATION, Character.MATH_SYMBOL, Character.OTHER_SYMBOL -> true;
            default -> false;
        };
    }

    private record Fence(String literal, String mark, int leadingSpace) {
        static Fence parse(String literal) {
            int i = 0;
            while (i < literal.length() && space(literal.codePointAt(i))) i += Character.charCount(literal.codePointAt(i));
            if (i == literal.length() || !punctuation(literal.codePointAt(i))) throw invalidTemplate();
            return new Fence(literal, Character.toString(literal.codePointAt(i)), i);
        }

        String read(IntSupplier next) {
            var part = new StringBuilder();
            int closing = mark.codePointAt(0);
            while (part.length() <= MAX_ALIAS + leadingSpace) {
                int cp = next.getAsInt();
                if (cp == closing) {
                    // Commit to the first mark. Never retry in what could be the body.
                    int end = part.length() - leadingSpace;
                    if (end < 1 || !part.substring(end).equals(literal.substring(0, leadingSpace))) return null;
                    String slot = part.substring(0, end);
                    return slotText(slot, MAX_ALIAS) && consume(next, literal, leadingSpace + mark.length()) ? slot : null;
                }
                if (cp < 0 || badText(cp)) return null;
                part.appendCodePoint(cp);
            }
            return null;
        }
    }

    private record Layout(String open, String rankOpen, Fence afterRank, Fence afterName) {
        static Layout parse(String template) {
            String name = "{name}", rank = "{rank}", message = "{message}";
            if (template == null || template.length() > MAX_TEMPLATE || !template.endsWith(message)
                    || template.codePoints().anyMatch(ServerChatFormat::badText)) throw invalidTemplate();
            int body = template.length() - message.length();
            int author = template.indexOf(name);
            if (author < 0 || author >= body) throw invalidTemplate();
            int rankStart = template.indexOf(rank);
            if (rankStart >= author) throw invalidTemplate();
            Fence afterName = Fence.parse(literal(template.substring(author + name.length(), body)));
            if (rankStart < 0) return new Layout(literal(template.substring(0, author)), "", null, afterName);
            String open = literal(template.substring(0, rankStart));
            int i = open.length();
            while (i > 0 && space(open.codePointBefore(i))) i -= Character.charCount(open.codePointBefore(i));
            if (i == 0 || !punctuation(open.codePointBefore(i))) throw invalidTemplate();
            return new Layout(open, Character.toString(open.codePointBefore(i)),
                    Fence.parse(literal(template.substring(rankStart + rank.length(), author))), afterName);
        }

        private static String literal(String text) {
            if (text.indexOf('{') >= 0 || text.indexOf('}') >= 0) throw invalidTemplate();
            return text;
        }
    }

    private static IllegalArgumentException invalidTemplate() { return new IllegalArgumentException("invalid server chat template"); }
}
