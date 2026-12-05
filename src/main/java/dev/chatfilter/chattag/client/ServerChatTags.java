package dev.chatfilter.chattag.client;

import com.mojang.authlib.GameProfile;
import dev.chatfilter.chattag.core.ServerChatFormat;
import dev.chatfilter.chattag.core.Settings;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.client.multiplayer.PlayerInfo;
import net.minecraft.locale.Language;
import net.minecraft.network.chat.ChatType;
import net.minecraft.network.chat.ChatTypeDecoration;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.FilterMask;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.network.chat.Style;
import net.minecraft.network.chat.TextColor;
import net.minecraft.network.chat.contents.PlainTextContents;
import net.minecraft.network.chat.contents.TranslatableContents;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.function.IntSupplier;

/** Configured display-only fallback for packets without a trustworthy sender UUID. */
public final class ServerChatTags {
    private static final int MAX_DEPTH = 32;
    private static final int MAX_NODES = 512;
    private static final int MAX_TEXT = 8192;
    private static final String PUBLIC_CHAT = "chat.type.text";
    private static final String SENDER_MARK = String.valueOf((char) 0);
    private static final String BODY_MARK = String.valueOf((char) 1);

    private ServerChatTags() {}

    static String currentAddress(Minecraft minecraft) {
        return ServerChatFormat.addressKey(remoteAddress(minecraft, minecraft.getConnection()));
    }

    private static String remoteAddress(Minecraft minecraft, ClientPacketListener connection) {
        if (connection == null || minecraft.isLocalServer() || !connection.getConnection().isConnected()
                || connection.getConnection().isMemoryConnection()) return null;
        var data = connection.getServerData();
        return data == null || data.isLan() ? null : data.ip;
    }

    public static Component present(Minecraft minecraft, Component displayed, ChatType.Bound bound) {
        return prepare(minecraft, displayed, bound).component();
    }

    public static ChatPresenter.Presentation prepare(Minecraft minecraft, Component displayed, ChatType.Bound bound) {
        var observation = ChatPresenter.Diagnostics.begin();
        var proposal = new ChatPresenter.InspectionProposal(bound == null ? ChatPresenter.InspectionSource.LITERAL_TEXT
                : ChatPresenter.InspectionSource.STRUCTURED_TEXT);
        Component output = displayed;
        try {
            var settings = ClientFeatures.settings();
            ChatPresenter.note(observation, ChatPresenter.Reason.NO_TEMPLATE);
            var connection = minecraft.getConnection();
            var format = connection == null ? null : settings.serverFormatFor(remoteAddress(minecraft, connection));
            if (bound != null && excluded(bound)) {
                proposal.fail(ChatPresenter.InspectionStatus.EXCLUDED, ChatPresenter.InspectionSource.STRUCTURED_TEXT);
                ChatPresenter.note(observation, ChatPresenter.Reason.EXCLUDED_CHANNEL);
            } else if (format == null) {
                proposal.fail(ChatPresenter.InspectionStatus.UNCONFIGURED, ChatPresenter.InspectionSource.NONE);
            } else if (format.selfDisplayName() != null) {
                output = compatible(displayed, bound, format, settings, connection.getLocalGameProfile(), observation, proposal);
            } else if (format.autoLayout()) {
                output = automatic(displayed, bound, format, settings, connection.getLocalGameProfile(),
                        connection.getOnlinePlayers(), minecraft, observation, proposal);
            } else {
                output = apply(displayed, bound, format, settings, connection.getLocalGameProfile(),
                        connection.getOnlinePlayers(), minecraft, observation);
                if (output == null) proposal.fail(ChatPresenter.InspectionStatus.HIDDEN, ChatPresenter.InspectionSource.NONE);
            }
            return proposal.presentation(output);
        } finally {
            ChatPresenter.Diagnostics.finish(bound == null ? ChatPresenter.Route.SYSTEM : ChatPresenter.Route.DISGUISED, observation);
        }
    }

    static Component apply(Component displayed, ChatType.Bound bound, ServerChatFormat format, Settings settings,
                           GameProfile local, Collection<PlayerInfo> players) {
        return apply(displayed, bound, format, settings, local, players, null);
    }

    private static Component apply(Component displayed, ChatType.Bound bound, ServerChatFormat format, Settings settings,
                                   GameProfile local, Collection<PlayerInfo> players, Minecraft minecraft) {
        return apply(displayed, bound, format, settings, local, players, minecraft, null);
    }

    private static Component apply(Component displayed, ChatType.Bound bound, ServerChatFormat format, Settings settings,
                                   GameProfile local, Collection<PlayerInfo> players, Minecraft minecraft,
                                   ChatPresenter.Observation observation) {
        if (format != null && format.selfDisplayName() != null)
            return compatible(displayed, bound, format, settings, local, observation, null);
        if (format != null && format.autoLayout())
            return automatic(displayed, bound, format, settings, local, players, minecraft, observation, null);
        ChatPresenter.note(observation, ChatPresenter.Reason.METADATA_UNKNOWN);
        if (observed(format == null, observation, ChatPresenter.Reason.NO_TEMPLATE)
                || !ServerNameMatches.validProfile(local) || players == null
                || (bound != null && observed(excluded(bound), observation, ChatPresenter.Reason.EXCLUDED_CHANNEL))) return displayed;
        // Filtering does not require a tag for the local player. Parse the configured layout first,
        // then resolve ONLY that author slot against this connection's packet-backed online list.
        var filterLine = new Line();
        ChatPresenter.note(observation, ChatPresenter.Reason.UNSUPPORTED_BODY);
        if (filterLine.read(displayed, bound, true)) {
            var author = format.parseAuthor(filterLine.text.toString());
            if (!observed(!insideSender(filterLine, author), observation, ChatPresenter.Reason.TEMPLATE_MISMATCH)
                    && !observed(!filterLine.safeForRules(displayed), observation, ChatPresenter.Reason.UNSUPPORTED_BODY)
                    && otherAuthor(filterLine.text.substring(author.start(), author.end()), format, local, players, minecraft, observation) != null) {
                return filterLine.filter(displayed, bound, author.messageStart(), settings, observation);
            }
        }
        Settings.Tag tag = settings.tagFor(local.getId(), local.getName());
        if (tag == null) return displayed;
        TextColor color = LegacyText.nameColor(tag.nameColor());
        if (color == null && tag.prefix().isEmpty() && tag.suffix().isEmpty()) return displayed;

        if (format.looseSelfAuthor()) return dynamicSelf(displayed, bound, format, tag, color, local, players, minecraft);
        var line = new Line();
        if (!line.read(displayed, bound, true)) return displayed;
        boolean confirmed = local.getId().equals(format.matchOwner());
        String expected = confirmed ? format.matchedName() : format.alias().isEmpty() ? local.getName() : format.alias();
        var author = format.matchName(line.text.toString(), expected);
        if (!insideSender(line, author)) return displayed;
        for (Run run : line.runs) {
            if (run.start >= author.messageStart()) break;
            if (run.style.isObfuscated()) return displayed;
        }
        var name = confirmed ? ServerNameMatches.baseName(expected, local.getName(), format.searchName()) : null;
        if (confirmed && name == null) return displayed;
        for (PlayerInfo player : players) {
            GameProfile other = player == null ? null : player.getProfile();
            if (!ServerNameMatches.validProfile(other)) return displayed;
            if (local.getId().equals(other.getId())) continue;
            if (expected.equalsIgnoreCase(other.getName()) || (confirmed
                    && expected.substring(name.start(), name.end()).equalsIgnoreCase(other.getName()))) return displayed;
            Component display = confirmed && minecraft != null ? ServerNameMatches.tabDisplay(minecraft, player) : player.getTabListDisplayName();
            if (hasDisplayName(display, expected)) return displayed;
            if (confirmed && display != null) {
                String slot = ServerNameMatches.project(format, LegacyText.candidateTitle(display, Style.EMPTY));
                if (expected.equalsIgnoreCase(slot)) return displayed;
            }
        }
        if (confirmed) return line.decorate(displayed, author.start() + name.start(), author.start() + name.end(), tag, color);
        // Unconfirmed/manual aliases keep C1 behavior, including the conservative color guard.
        if (color != null && (author.end() - author.start() != local.getName().length()
                || LegacyText.uniqueAccountStart(line.text.subSequence(author.start(), author.end()), local.getName()) != 0)) {
            color = null;
        }
        return line.decorate(displayed, author.start(), author.end(), tag, color);
    }

    /** Filtering only. Neither this resolver nor raw metadata can authenticate a text-only packet. */
    static GameProfile otherAuthor(String slot, ServerChatFormat format, GameProfile local,
                                   Collection<PlayerInfo> players, Minecraft minecraft) {
        return otherAuthor(slot, format, local, players, minecraft, null);
    }

    private static GameProfile otherAuthor(String slot, ServerChatFormat format, GameProfile local,
                                          Collection<PlayerInfo> players, Minecraft minecraft,
                                          ChatPresenter.Observation observation) {
        return otherAuthor(slot, format, local, players, minecraft, observation, null);
    }

    private static GameProfile otherAuthor(String slot, ServerChatFormat format, GameProfile local,
                                          Collection<PlayerInfo> players, Minecraft minecraft,
                                          ChatPresenter.Observation observation, String autoHeading) {
        if (slot == null || format == null || !format.acceptsName(slot))
            return refuse(observation, ChatPresenter.Reason.TEMPLATE_MISMATCH);
        if (!ServerNameMatches.validProfile(local) || players == null)
            return refuse(observation, ChatPresenter.Reason.METADATA_UNKNOWN);
        if (LegacyText.containsAccountWord(slot, local.getName()) || selfClueFor(slot, format, local))
            return refuse(observation, ChatPresenter.Reason.SELF_OR_POSSIBLE_SELF);
        var budget = new MetadataBudget();
        var rows = new ArrayList<FilterRow>();
        GameProfile found = null;
        int candidates = 0;
        boolean unknown = false, conflict = false, self = false;
        // Phase one: bounded summaries, not a copy of an unbounded Collection. Do not return a
        // successful candidate here: an earlier OR later row may collide with its identity.
        for (PlayerInfo player : players) {
            if (rows.size() == 4096) return refuse(observation, ChatPresenter.Reason.METADATA_BUDGET);
            GameProfile profile = player == null ? null : player.getProfile();
            if (profile == null || profile.getId() == null || profile.getName() == null || profile.getName().isEmpty())
                return refuse(observation, ChatPresenter.Reason.METADATA_UNKNOWN);
            String account = profile.getName();
            if (account.length() > 256 || !budget.charge(account.length(), 0))
                return refuse(observation, ChatPresenter.Reason.METADATA_BUDGET);
            if (!rawKnown(account)) unknown = true;
            boolean valid = ServerNameMatches.validProfile(profile);
            Component display = minecraft == null ? player.getTabListDisplayName() : ServerNameMatches.tabDisplay(minecraft, player);
            String title = null, raw = null;
            boolean unreadable = false;
            if (display != null) {
                var measure = new MetadataRead(budget, false);
                if (!measure.read(display, 0)) {
                    if (budget.exhausted) return refuse(observation, ChatPresenter.Reason.METADATA_BUDGET);
                    unknown = true;
                } else {
                    // Prevalidation bounds every candidateTitle read, including empty nodes. Its
                    // original legacy-code/style semantics remain untouched. Reserve its full read
                    // even if the old reader stops early; repeated work is never free.
                    if (!budget.charge(measure.characters, measure.nodes))
                        return refuse(observation, ChatPresenter.Reason.METADATA_BUDGET);
                    title = LegacyText.candidateTitle(display, Style.EMPTY);
                    if (title == null) {
                        unreadable = true;
                        var literal = new MetadataRead(budget, true);
                        if (!literal.read(display, 0)) {
                            if (budget.exhausted) return refuse(observation, ChatPresenter.Reason.METADATA_BUDGET);
                            unknown = true;
                        } else {
                            raw = literal.text.toString();
                            if (!rawKnown(raw)) unknown = true;
                        }
                    }
                }
            }
            // Projection is an additional bounded positive-read attempt, not free metadata work.
            if (title != null && !budget.charge(title.length(), 0))
                return refuse(observation, ChatPresenter.Reason.METADATA_BUDGET);
            String projected = ServerNameMatches.project(format, title);
            boolean accountWord = valid && LegacyText.containsAccountWord(slot, account);
            boolean accountMatch = valid && ServerNameMatches.selfName(slot, account) != null;
            boolean displayMatch = valid && (slot.equalsIgnoreCase(title) || slot.equalsIgnoreCase(projected));
            if (accountWord && !accountMatch) conflict = true;
            boolean positive = accountMatch || displayMatch;
            if (positive) {
                candidates++;
                found = profile;
                if (local.getId().equals(profile.getId()) || local.getName().equalsIgnoreCase(account)) self = true;
            }
            rows.add(new FilterRow(profile, valid, title == null ? raw : title, unreadable, positive, accountWord));
        }
        if (candidates > 1) conflict = true; // Duplicate rows count, even the very same PlayerInfo.
        int authorRows = 0, localRows = 0;
        var knownAccounts = new java.util.HashSet<String>();
        for (FilterRow row : rows) if (row.valid) knownAccounts.add(fold(row.profile.getName()));
        if (format.autoLayout() && autoHeading != null) {
            // Veto-only original header conflicts; never promote a title token to an author.
            // The known fixed bedwars rank has already been excluded from this projection.
            if (LegacyText.containsAccountWord(autoHeading, local.getName())) self = true;
            var headingWords = java.util.regex.Pattern.compile("[\\p{L}\\p{N}\\p{M}\\p{Pc}]+").matcher(autoHeading);
            while (headingWords.find()) {
                String word = headingWords.group();
                if (Settings.isAccountName(word) && knownAccounts.contains(fold(word))
                        && !slot.equalsIgnoreCase(word)) conflict = true;
            }
        }
        // Phase two uses only bounded, per-call summaries. No second tree traversal/budget reset.
        for (FilterRow row : rows) {
            GameProfile profile = row.profile;
            String account = profile.getName();
            boolean localId = local.getId().equals(profile.getId());
            boolean localAccount = local.getName().equalsIgnoreCase(account);
            boolean authorId = found != null && found.getId().equals(profile.getId());
            boolean authorAccount = found != null && found.getName().equalsIgnoreCase(account);
            boolean localRow = localId || localAccount;
            boolean authorRow = authorId || authorAccount;
            if (localRow && (++localRows > 1 || !localId || !localAccount || !row.valid)) conflict = true;
            if (authorRow && (++authorRows > 1 || !authorId || !authorAccount || !row.valid)) conflict = true;
            boolean accountClue = clue(account, slot, found, local, format, row.valid);
            boolean displayClue = row.text != null && clue(row.unreadable ? row.text : autoMetadataWords(row.text, format),
                    slot, found, local, format, !row.unreadable);
            boolean relevant = localRow || authorRow || row.accountWord || accountClue || displayClue;
            if (!relevant) continue; // Only COMPLETE, known unrelated rows can reach this point.
            if (!row.valid || (row.unreadable && (localRow || authorRow || row.accountWord || found != null))) conflict = true;
            if (row.accountWord && !row.positive) conflict = true;
            if (!localRow && !authorRow && (accountClue || displayClue)
                    && (found != null || row.accountWord || !row.valid)) conflict = true;
            if (row.text != null && (localRow || authorRow)) {
                if (!localRow && (LegacyText.containsAccountWord(autoMetadataWords(row.text, format), local.getName()) || selfClueFor(autoMetadataWords(row.text, format), format, local))) self = true;
                if (localRow && found != null && !local.getId().equals(found.getId())
                        && (containsClue(row.text, slot, !row.unreadable) || LegacyText.containsAccountWord(row.text, found.getName()))) conflict = true;
                // A safe title on the selected/local row cannot conceal a second online account.
                // Token collection is veto-only, never a positive identity parser.
                var words = java.util.regex.Pattern.compile("[\\p{L}\\p{N}\\p{M}\\p{Pc}]+").matcher(autoMetadataWords(row.text, format));
                while (words.find()) {
                    String word = words.group();
                    if (Settings.isAccountName(word) && knownAccounts.contains(fold(word))
                            && !account.equalsIgnoreCase(word)) conflict = true;
                }
            }
        }
        if (unknown) return refuse(observation, ChatPresenter.Reason.METADATA_UNKNOWN);
        if (conflict) return refuse(observation, ChatPresenter.Reason.IDENTITY_DISPLAY_CONFLICT);
        if (self) return refuse(observation, ChatPresenter.Reason.SELF_OR_POSSIBLE_SELF);
        if (candidates != 1) return refuse(observation, ChatPresenter.Reason.AUTHOR_UNCONFIRMED);
        return found;
    }

    private record FilterRow(GameProfile profile, boolean valid, String text, boolean unreadable,
                             boolean positive, boolean accountWord) {}

    private static GameProfile refuse(ChatPresenter.Observation observation, ChatPresenter.Reason reason) {
        ChatPresenter.note(observation, reason);
        return null;
    }

    private static String fold(String account) { return account.toLowerCase(java.util.Locale.ROOT); }

    private static boolean containsLiteral(String text, String clue) {
        if (clue == null || clue.isEmpty()) return false;
        for (int i = 0; i <= text.length() - clue.length(); i++)
            if (text.regionMatches(true, i, clue, 0, clue.length())) return true;
        return false;
    }

    private static boolean selfClue(String text, ServerChatFormat format) {
        return possibleLocalAlias(text, format.alias()) || possibleLocalAlias(text, format.matchedName())
                || possibleLocalAlias(text, format.searchName());
    }

    /** Complete legal accounts/safe titles have word boundaries; weak raw text stays veto-only.
     * A distinct account such as qaz2 is not qaz. This does not change the original slot self veto. */
    private static boolean containsClue(String text, String clue, boolean completeTokens) {
        if (!completeTokens) return containsLiteral(text, clue);
        if (clue == null || clue.isEmpty()) return false;
        for (int i = 0; i <= text.length() - clue.length(); i++) {
            int end = i + clue.length();
            if (text.regionMatches(true, i, clue, 0, clue.length())
                    && (i == 0 || !clueWord(text.codePointBefore(i)))
                    && (end == text.length() || !clueWord(text.codePointAt(end)))) return true;
        }
        return false;
    }

    private static boolean clueWord(int cp) {
        int type = Character.getType(cp);
        return Character.isLetterOrDigit(cp) || type == Character.LETTER_NUMBER || type == Character.OTHER_NUMBER
                || type == Character.NON_SPACING_MARK
                || type == Character.COMBINING_SPACING_MARK || type == Character.ENCLOSING_MARK
                || type == Character.CONNECTOR_PUNCTUATION;
    }

    private static String autoInputClue(ServerChatFormat format, GameProfile local) {
        // A saveable different account is not evidence that a confirmed peer is local.
        return format.autoLoginName().equalsIgnoreCase(local.getName()) ? format.autoLoginName() : "";
    }

    private static boolean selfClueFor(String text, ServerChatFormat format, GameProfile local) {
        return format.autoLayout() ? containsClue(text, autoInputClue(format, local), true) : selfClue(text, format);
    }

    private static boolean clue(String text, String slot, GameProfile author, GameProfile local,
                                ServerChatFormat format, boolean completeTokens) {
        if (format.autoLayout()) return containsClue(text, slot, completeTokens)
                || containsClue(text, local.getName(), completeTokens)
                || containsClue(text, autoInputClue(format, local), completeTokens)
                || (author != null && containsClue(text, author.getName(), completeTokens));
        return containsClue(text, slot, completeTokens) || containsClue(text, local.getName(), completeTokens)
                || containsClue(text, format.alias(), completeTokens) || containsClue(text, format.matchedName(), completeTokens)
                || containsClue(text, format.searchName(), completeTokens)
                || (author != null && containsClue(text, author.getName(), completeTokens));
    }

    /** Original UTF-16, continuous across literal runs. No decoding, trimming or Unicode guessing. */
    private static boolean rawKnown(String text) {
        for (int i = 0; i < text.length();) {
            char first = text.charAt(i);
            if (Character.isSurrogate(first) && (!Character.isHighSurrogate(first) || i + 1 == text.length()
                    || !Character.isLowSurrogate(text.charAt(i + 1)))) return false;
            int cp = text.codePointAt(i);
            if (cp == '§' || Character.isISOControl(cp) || cp == 0x2028 || cp == 0x2029
                    || Character.getType(cp) == Character.FORMAT || Character.getType(cp) == Character.NON_SPACING_MARK
                    || Character.getType(cp) == Character.COMBINING_SPACING_MARK || Character.getType(cp) == Character.ENCLOSING_MARK) return false;
            i += Character.charCount(cp);
        }
        return true;
    }

    private static final class MetadataBudget {
        int characters, nodes;
        boolean exhausted;
        boolean charge(int chars, int count) {
            if (chars > 262144 - characters || count > 32768 - nodes) { exhausted = true; return false; }
            characters += chars;
            nodes += count;
            return true;
        }
    }

    /** Structural preflight does NOT apply the raw-fallback restrictions to safe candidateTitle. */
    private static final class MetadataRead {
        final MetadataBudget budget;
        final StringBuilder text;
        int characters, nodes;
        MetadataRead(MetadataBudget budget, boolean literal) {
            this.budget = budget;
            text = literal ? new StringBuilder() : null;
        }
        boolean read(Component component, int depth) {
            if (depth > 32 || nodes == 512) { budget.exhausted = true; return false; }
            nodes++;
            if (!budget.charge(0, 1)) return false;
            if (component == null || !(component.getContents() instanceof PlainTextContents literal)) return false;
            String value = literal.text();
            if (value.length() > 256 - characters) { budget.exhausted = true; return false; }
            if (!budget.charge(value.length(), 0)) return false;
            characters += value.length();
            if (text != null) text.append(value);
            for (Component child : component.getSiblings()) if (!read(child, depth + 1)) return false;
            return true;
        }
    }

    private static boolean possibleLocalAlias(String slot, String alias) {
        if (alias.isEmpty()) return false;
        // A saved self alias/candidate must never become evidence for somebody else's body.
        for (int i = 0; i <= slot.length() - alias.length(); i++) {
            if (slot.regionMatches(true, i, alias, 0, alias.length())) return true;
        }
        return false;
    }

    private static boolean observed(boolean value, ChatPresenter.Observation observation, ChatPresenter.Reason reason) {
        if (value) ChatPresenter.note(observation, reason);
        return value;
    }

    /** Player UUID was already validated by ChatPresenter; the template proves only display boundaries. */
    static Component filterTrustedBody(Component displayed, ChatType.Bound bound, ServerChatFormat format,
                                       Settings settings, Component originalBody) {
        return filterTrustedBody(displayed, bound, format, settings, originalBody, null);
    }

    static Component filterTrustedBody(Component displayed, ChatType.Bound bound, ServerChatFormat format,
                                       Settings settings, Component originalBody, ChatPresenter.Observation observation) {
        if (observed(format == null, observation, ChatPresenter.Reason.NO_TEMPLATE)
                || observed(excluded(bound), observation, ChatPresenter.Reason.EXCLUDED_CHANNEL)) return originalBody;
        var line = new Line();
        ChatPresenter.note(observation, ChatPresenter.Reason.UNSUPPORTED_BODY);
        if (!line.read(displayed, bound, true) || line.senderStart < 0 || !line.safeForRules(displayed)) return originalBody;
        if (format.autoLayout()) return line.visibleBody(line.bodyStart).filter(settings, originalBody, observation);
        var author = format.parseAuthor(line.text.toString());
        if (observed(!insideSender(line, author), observation, ChatPresenter.Reason.TEMPLATE_MISMATCH)) return originalBody;
        return line.visibleBody(author.messageStart()).filter(settings, originalBody, observation);
    }

    private static Component dynamicSelf(Component displayed, ChatType.Bound bound, ServerChatFormat format,
                                         Settings.Tag tag, TextColor color, GameProfile local,
                                         Collection<PlayerInfo> players, Minecraft minecraft) {
        if (!ServerNameMatches.loginMatches(format, local)) return displayed;
        // Identify from the bounded heading FIRST. A failed first fence must never retry in CONTENT.
        var head = authorHead(displayed, bound, format);
        if (head == null) return displayed;
        var author = head.author();
        String slot = head.text().substring(author.start(), author.end());
        var name = ServerNameMatches.selfName(slot, local.getName());
        if (name == null || ServerNameMatches.selfConflict(format, local, players, slot, minecraft)) return displayed;
        // Only after identity/slot selection, visit the body to retain its styled runs, subject to old limits.
        var line = new Line();
        if (!line.read(displayed, bound, true) || !insideSender(line, author)) return displayed;
        return line.decorate(displayed, author.start() + name.start(), author.start() + name.end(), tag, color);
    }

    private static boolean hasDisplayName(Component display, String expected) {
        if (display == null) return false;
        var probe = new Line();
        return probe.plain(display, Style.EMPTY, 0, expected.length()) && expected.equalsIgnoreCase(probe.text.toString());
    }

    record Heading(String name, String title) {}

    static Heading heading(Component raw, ChatType.Bound bound, ServerChatFormat format) {
        Component component = bound == null ? raw : bound.decorate(raw);
        var head = authorHead(component, bound, format);
        if (head == null) return null;
        var author = head.author();
        return new Heading(head.text().substring(author.start(), author.end()), format.authorTitle(head.text(), author));
    }

    private record AuthorHead(String text, ServerChatFormat.Author author) {}

    private static AuthorHead authorHead(Component component, ChatType.Bound bound, ServerChatFormat format) {
        ServerChatFormat.Author author;
        String text;
        if (component.getContents() instanceof PlainTextContents) {
            var prefix = new HeadingInput(component);
            author = format.parseAuthor(prefix);
            text = prefix.text.toString();
        } else {
            var line = new Line();
            if (!line.read(component, bound, false)) return null;
            text = line.text.toString();
            author = format.parseAuthor(text);
            if (!insideSender(line, author) || line.runs.stream().anyMatch(run -> run.style().isObfuscated())) return null;
        }
        return author == null ? null : new AuthorHead(text, author);
    }

    /** A trusted SENDER can omit template literals supplied by its outer translation (e.g. < and >). */
    static String senderSlot(Component displayed, ChatType.Bound bound, ServerChatFormat format) {
        if (!(displayed.getContents() instanceof TranslatableContents)) return null;
        var line = new Line();
        // Siblings may be a HUD tail; they are not part of the structured translation's author/body layout.
        var root = MutableComponent.create(displayed.getContents()).setStyle(displayed.getStyle());
        if (!line.read(root, bound, false) || line.senderStart < 0) return null;
        if (format.autoLayout()) return format.nameInTitle(line.text.substring(line.senderStart, line.senderEnd));
        var author = format.parseAuthor(line.text.toString());
        if (!insideSender(line, author) || author.end() != line.senderEnd
                || line.runs.stream().anyMatch(run -> run.style().isObfuscated())) return null;
        return line.text.substring(author.start(), author.end());
    }

    private static boolean insideSender(Line line, ServerChatFormat.Author author) {
        return author != null && (line.senderStart < 0 || (author.start() >= line.senderStart && author.end() <= line.senderEnd
                && author.messageStart() == line.bodyStart));
    }

    /** Visits literal runs lazily: the parser stops at the author's fence, not at the end of a literal. */
    private static final class HeadingInput implements IntSupplier {
        private final ArrayDeque<Frame> stack = new ArrayDeque<>();
        private final StringBuilder text;
        private final Line captured;
        private int nodes;
        private boolean exceeded;

        HeadingInput(Component component) { this(component, false); }

        HeadingInput(Component component, boolean capture) {
            captured = capture ? new Line() : null;
            text = capture ? captured.text : new StringBuilder();
            stack.push(new Frame(component, Style.EMPTY));
        }

        @Override
        public int getAsInt() {
            while (!stack.isEmpty()) {
                var frame = stack.peek();
                if (frame.literal == null) {
                    if (stack.size() > MAX_DEPTH + 1 || ++nodes > MAX_NODES) { exceeded = true; return -1; }
                    if (!(frame.component.getContents() instanceof PlainTextContents plain)) return -1;
                    frame.literal = plain.text();
                }
                if (frame.cursor < frame.literal.length()) {
                    if (frame.style.isObfuscated()) return -1;
                    int cp = frame.literal.codePointAt(frame.cursor);
                    frame.cursor += Character.charCount(cp);
                    int start = text.length();
                    text.appendCodePoint(cp);
                    if (captured != null) captured.runs.add(new Run(start, text.length(), frame.style));
                    return cp;
                }
                List<Component> siblings = frame.component.getSiblings();
                if (frame.child >= siblings.size()) stack.pop();
                else stack.push(new Frame(siblings.get(frame.child++), frame.style));
            }
            return -1;
        }

        boolean safeHeading(int end) {
            return captured.runs.stream().noneMatch(run -> run.start() < end && run.style().getHoverEvent() != null
                    && run.style().getHoverEvent().equals(FilterMask.FILTERED_STYLE.getHoverEvent()));
        }

        Component decorate(Component original, ServerChatFormat.Author name, Settings.Tag tag) {
            // A colon parser peeks one code point into the body when there is no space. Keep it in its original literal run.
            Run last = captured.runs.getLast();
            if (last.start() >= name.messageStart()) {
                stack.peek().cursor -= last.end() - last.start();
                captured.runs.removeLast();
                text.setLength(last.start());
            }
            Component decorated = captured.decorate(original, name.start(), name.end(), tag, LegacyText.nameColor(tag.nameColor()));
            if (decorated == original) return original;
            var output = Component.empty().append(decorated);
            // Earlier frames already consumed their entire literal. Keep unvisited subtrees opaque.
            for (Frame frame : stack) {
                if (frame.literal != null && frame.cursor < frame.literal.length())
                    output.append(Component.literal(frame.literal.substring(frame.cursor)).setStyle(frame.style));
                else if (frame.literal == null) {
                    appendTail(output, frame.component, frame.style);
                    continue;
                }
                var siblings = frame.component.getSiblings();
                for (int i = frame.child; i < siblings.size(); i++) {
                    Component child = siblings.get(i);
                    appendTail(output, child, child.getStyle().applyTo(frame.style));
                }
            }
            return output;
        }

        private static void appendTail(MutableComponent output, Component tail, Style style) {
            var copy = MutableComponent.create(tail.getContents()).setStyle(style);
            tail.getSiblings().forEach(copy::append);
            output.append(copy);
        }

        private static final class Frame {
            final Component component;
            final Style style;
            String literal;
            int cursor, child;

            Frame(Component component, Style parent) {
                this.component = component;
                this.style = component.getStyle().applyTo(parent);
            }
        }
    }

    static boolean excluded(ChatType.Bound bound) {
        var type = bound.chatType();
        return bound.targetName().isPresent() || type.is(ChatType.SAY_COMMAND) || type.is(ChatType.EMOTE_COMMAND)
                || type.is(ChatType.MSG_COMMAND_INCOMING) || type.is(ChatType.MSG_COMMAND_OUTGOING)
                || type.is(ChatType.TEAM_MSG_COMMAND_INCOMING) || type.is(ChatType.TEAM_MSG_COMMAND_OUTGOING)
                || excludedKey(type.value().chat().translationKey());
    }

    private static boolean excludedKey(String key) {
        return key.equals("chat.type.announcement") || key.equals("chat.type.emote")
                || key.startsWith("commands.message.") || key.startsWith("chat.type.team.")
                || key.equals("chat.type.party") || key.startsWith("chat.type.party.");
    }

    /** One call-local boundary result, shared by actual rules, decoration and inspection. */
    static final class Parsed {
        final Line line;
        final ChatPresenter.InspectionSource source;
        ServerChatFormat.Author author;
        int headStart, headEnd, messageStart;
        boolean displayNameMatched;
        ChatPresenter.InspectionStatus status;

        Parsed(Line line, ChatPresenter.InspectionSource source) { this.line = line; this.source = source; }

        static Parsed read(Component displayed, ChatType.Bound bound, ServerChatFormat format, String trustedAccount) {
            var line = new Line();
            var source = trustedAccount != null ? ChatPresenter.InspectionSource.PLAYER
                    : displayed.getContents() instanceof TranslatableContents
                    ? ChatPresenter.InspectionSource.STRUCTURED_TEXT : ChatPresenter.InspectionSource.LITERAL_TEXT;
            var parsed = new Parsed(line, source);
            parsed.status = ChatPresenter.InspectionStatus.UNSUPPORTED;
            if (bound != null && excluded(bound)) { parsed.status = ChatPresenter.InspectionStatus.EXCLUDED; return parsed; }
            ServerChatFormat.AutoHeading literalHeading = null;
            if (trustedAccount == null && format != null && format.autoLayout()
                    && displayed.getContents() instanceof PlainTextContents) {
                // Commit to the first fence before visiting any body or metadata tree.
                var prefix = new HeadingInput(displayed);
                literalHeading = ServerChatFormat.automatic(prefix);
                if (literalHeading == null) {
                    String seen = prefix.text.toString();
                    boolean angle = seen.startsWith("<");
                    int fence = angle ? seen.indexOf('>') : firstColon(seen);
                    int headingLength = (fence < 0 ? seen.length() : fence) - (angle ? 1 : 0);
                    parsed.status = prefix.exceeded || headingLength > ServerChatFormat.MAX_ALIAS
                            ? ChatPresenter.InspectionStatus.LIMIT_EXCEEDED : ChatPresenter.InspectionStatus.BOUNDARY_FAILED;
                    return parsed;
                }
            }
            if (!line.read(displayed, bound, true)) {
                if (line.exceeded) parsed.status = ChatPresenter.InspectionStatus.LIMIT_EXCEEDED;
                return parsed;
            }
            if (!line.inspectionSafe() || !safeText(line.text.toString())) return parsed;
            if (line.senderStart >= 0) {
                parsed.headStart = line.senderStart;
                parsed.headEnd = line.senderEnd;
                parsed.messageStart = line.bodyStart;
                String title = line.text.substring(line.senderStart, line.senderEnd);
                if (title.length() > ServerChatFormat.MAX_ALIAS) {
                    parsed.status = ChatPresenter.InspectionStatus.LIMIT_EXCEEDED;
                    return parsed;
                }
                if (trustedAccount != null) {
                    var known = ServerChatFormat.autoTitle(title);
                    if (known != null && title.substring(known.nameStart(), known.nameEnd()).equalsIgnoreCase(trustedAccount)
                            && ServerNameMatches.selfName(autoMetadataWords(title, format), trustedAccount) != null)
                        parsed.author = new ServerChatFormat.Author(line.senderStart + known.nameStart(),
                                line.senderStart + known.nameEnd(), line.bodyStart);
                    else {
                        var name = ServerNameMatches.selfName(title, trustedAccount);
                        if (name != null) parsed.author = new ServerChatFormat.Author(line.senderStart + name.start(),
                                line.senderStart + name.end(), line.bodyStart);
                    }
                } else if (format != null && format.autoLayout()) {
                    var heading = ServerChatFormat.autoTitle(title);
                    if (heading != null) parsed.author = new ServerChatFormat.Author(line.senderStart + heading.nameStart(),
                            line.senderStart + heading.nameEnd(), line.bodyStart);
                } else if (format != null) parsed.author = format.parseAuthor(line.text.toString());
                parsed.status = parsed.author != null && insideSender(line, parsed.author)
                        ? ChatPresenter.InspectionStatus.READY : ChatPresenter.InspectionStatus.NAME_UNLOCATED;
                if (parsed.status != ChatPresenter.InspectionStatus.READY) parsed.author = null;
                return parsed;
            }
            if (trustedAccount != null) return parsed;
            if (format == null) { parsed.status = ChatPresenter.InspectionStatus.UNCONFIGURED; return parsed; }
            if (format.autoLayout()) {
                var heading = literalHeading;
                if (heading == null) { parsed.status = ChatPresenter.InspectionStatus.BOUNDARY_FAILED; return parsed; }
                parsed.author = heading.author();
                parsed.headStart = heading.headStart();
                parsed.headEnd = heading.headEnd();
                parsed.messageStart = heading.messageStart();
            } else {
                parsed.author = format.parseAuthor(line.text.toString());
                if (parsed.author == null) { parsed.status = ChatPresenter.InspectionStatus.BOUNDARY_FAILED; return parsed; }
                parsed.headStart = 0;
                parsed.headEnd = parsed.author.end();
                parsed.messageStart = parsed.author.messageStart();
            }
            parsed.status = ChatPresenter.InspectionStatus.READY;
            return parsed;
        }

        String name() { return author == null ? "" : line.text.substring(author.start(), author.end()); }
        String title() { return line.text.substring(headStart, headEnd); }
        Component decorate(Component displayed, Settings.Tag tag) {
            return author == null ? displayed : line.decorate(displayed, author.start(), author.end(), tag, LegacyText.nameColor(tag.nameColor()));
        }
        Component decorateSender(Component sender, Settings.Tag tag, Style parent) {
            if (author == null || line.senderStart < 0) return null;
            var senderLine = new Line();
            if (!senderLine.plain(sender, parent, 0, ServerChatFormat.MAX_ALIAS) || !senderLine.inspectionSafe()) return null;
            return senderLine.decorate(sender, author.start() - line.senderStart, author.end() - line.senderStart,
                    tag, LegacyText.nameColor(tag.nameColor()));
        }
        boolean rulesSafe(Component displayed) { return line.safeForRules(displayed); }
        Component filterBody(Settings settings, Component originalBody, ChatPresenter.Observation observation) {
            return line.visibleBody(messageStart).filter(settings, originalBody, observation);
        }
        void finish(ChatPresenter.InspectionProposal proposal, Component output, ChatType.Bound bound, boolean senderOnly) {
            if (proposal == null) return;
            if (output == null) { proposal.fail(ChatPresenter.InspectionStatus.HIDDEN, source); return; }
            if (status != ChatPresenter.InspectionStatus.READY && status != ChatPresenter.InspectionStatus.NAME_UNLOCATED) {
                proposal.fail(status, source); return;
            }
            String body;
            if (senderOnly) body = line.text.substring(messageStart);
            else {
                // Read the actual final body; boundary is already proven, no second author parser/rule pass.
                var finalLine = new Line();
                if (!finalLine.read(output, bound, true) || !finalLine.inspectionSafe() || !safeText(finalLine.text.toString())) {
                    proposal.fail(finalLine.exceeded ? ChatPresenter.InspectionStatus.LIMIT_EXCEEDED
                            : ChatPresenter.InspectionStatus.UNSUPPORTED, source); return;
                }
                int start = finalLine.senderStart >= 0 ? finalLine.bodyStart : messageStart;
                if (start > finalLine.text.length()) { proposal.fail(ChatPresenter.InspectionStatus.UNSUPPORTED, source); return; }
                body = finalLine.text.substring(start);
            }
            snapshot(proposal, body);
        }
        void finishBody(ChatPresenter.InspectionProposal proposal, Object finalBody) { finishBody(proposal, finalBody, Style.EMPTY); }

        void finishBody(ChatPresenter.InspectionProposal proposal, Object finalBody, Style parent) {
            if (proposal == null) return;
            if (status != ChatPresenter.InspectionStatus.READY && status != ChatPresenter.InspectionStatus.NAME_UNLOCATED) {
                proposal.fail(status, source); return;
            }
            var body = new Line();
            boolean read = finalBody instanceof Component c ? body.plain(c, parent, 0, MAX_TEXT)
                    : finalBody instanceof String text && body.add(text, parent, MAX_TEXT);
            if (!read || !body.inspectionSafe() || !safeText(body.text.toString())) {
                proposal.fail(body.exceeded ? ChatPresenter.InspectionStatus.LIMIT_EXCEEDED
                        : ChatPresenter.InspectionStatus.UNSUPPORTED, source); return;
            }
            snapshot(proposal, body.text.toString());
        }
        private void snapshot(ChatPresenter.InspectionProposal proposal, String body) {
            boolean named = author != null;
            proposal.set(new ChatPresenter.InspectionSnapshot(status, source,
                    named ? line.text.substring(headStart, author.start()).strip() : "",
                    named ? line.text.substring(author.end(), headEnd).strip() : "", name(), body,
                    named, true, false));
        }
    }

    /** A public translation establishes slots without traversing either argument. */
    record PublicSlots(TranslatableContents translation, int sender, int body) {
        static PublicSlots read(Component displayed, ChatType.Bound bound) {
            if (!(displayed.getContents() instanceof TranslatableContents translation)) return null;
            String key = translation.getKey();
            int sender = 0, body = 1;
            Object[] args = translation.getArgs();
            if (args.length != 2 || excludedKey(key) || key.equals("chat.type.team")
                    || key.equals("chat.type.private") || key.startsWith("chat.type.private.")
                    || key.equals("chat.type.whisper") || key.startsWith("chat.type.whisper.")
                    || key.equals("chat.type.guild") || key.startsWith("chat.type.guild.")) return null;
            if (bound == null) {
                if (!key.equals(PUBLIC_CHAT) || translation.getFallback() != null) return null;
            } else {
                if (excluded(bound)) return null;
                var decoration = bound.chatType().value().chat();
                var parameters = decoration.parameters();
                if (!key.equals(decoration.translationKey()) || parameters.size() != 2) return null;
                sender = parameters.indexOf(ChatTypeDecoration.Parameter.SENDER);
                body = parameters.indexOf(ChatTypeDecoration.Parameter.CONTENT);
                if (sender < 0 || body < 0 || !bound.name().equals(args[sender])) return null;
            }
            String shape = publicShape(translation, sender, body);
            if (shape == null) return null;
            int s = shape.indexOf(SENDER_MARK), b = shape.indexOf(BODY_MARK);
            return s < 0 || b < 0 || s != shape.lastIndexOf(SENDER_MARK) || b != shape.lastIndexOf(BODY_MARK)
                    || excludedTextHead(shape.substring(0, Math.min(s, b)).replaceFirst("[:：]\\s*$", ""))
                    ? null : new PublicSlots(translation, sender, body);
        }

        Object senderArg() { return translation.getArgs()[sender]; }
        Object bodyArg() { return translation.getArgs()[body]; }

        Component replace(Component original, Object newSender, Object newBody) {
            if (newSender == senderArg() && newBody == bodyArg()) return original;
            Object[] args = translation.getArgs().clone();
            args[sender] = newSender;
            args[body] = newBody;
            var output = MutableComponent.create(new TranslatableContents(translation.getKey(), translation.getFallback(), args))
                    .setStyle(original.getStyle());
            original.getSiblings().forEach(output::append);
            return output;
        }

        Object filter(Component displayed, Settings settings, ChatPresenter.Observation observation) {
            ChatPresenter.note(observation, ChatPresenter.Reason.UNSUPPORTED_BODY);
            var line = new Line();
            Object original = bodyArg();
            if (!line.argument(original, displayed.getStyle()) || !line.safeForRules(displayed) || !safeText(line.text.toString()))
                return original;
            // A replacement may be a Component even when the original argument was a String.
            var unchanged = original instanceof Component component ? component : Component.literal((String) original);
            var filtered = line.visibleBody(0).filter(settings, unchanged, observation);
            return filtered == unchanged ? original : filtered;
        }
    }

    private static String publicShape(TranslatableContents translation, int sender, int body) {
        String key = translation.getKey(), fallback = translation.getFallback();
        var language = Language.getInstance();
        if (key.length() > ServerChatFormat.MAX_TEMPLATE || (fallback != null && fallback.length() > ServerChatFormat.MAX_TEMPLATE)
                || language.getComponent(key) != null) return null;
        String translated = language.getOrDefault(key, fallback == null ? key : fallback);
        if (translated.length() > ServerChatFormat.MAX_TEMPLATE || translated.contains(SENDER_MARK) || translated.contains(BODY_MARK))
            return null;
        Object[] placeholders = new Object[2];
        placeholders[sender] = SENDER_MARK;
        placeholders[body] = BODY_MARK;
        var shape = new StringBuilder();
        new TranslatableContents(key, fallback, placeholders).visit(part -> {
            shape.append(part);
            return Optional.empty();
        });
        return shape.toString();
    }

    private static int firstColon(String text) {
        int ascii = text.indexOf(':'), wide = text.indexOf('：');
        return ascii < 0 ? wide : wide < 0 ? ascii : Math.min(ascii, wide);
    }

    private static boolean safeText(String text) {
        return text.codePoints().noneMatch(cp -> cp == '§' || cp == 0x2028 || cp == 0x2029
                || Character.isISOControl(cp) || Character.getType(cp) == Character.FORMAT
                || Character.getType(cp) == Character.SURROGATE);
    }

    private static ChatPresenter.InspectionStatus inspectionReason(ChatPresenter.Observation observation) {
        if (observation == null) return ChatPresenter.InspectionStatus.AUTHOR_UNCONFIRMED;
        return switch (ChatPresenter.inspectionDecision(observation)) {
            case IDENTITY_DISPLAY_CONFLICT -> ChatPresenter.InspectionStatus.IDENTITY_CONFLICT;
            case METADATA_UNKNOWN -> ChatPresenter.InspectionStatus.METADATA_UNKNOWN;
            case METADATA_BUDGET -> ChatPresenter.InspectionStatus.METADATA_BUDGET;
            default -> ChatPresenter.InspectionStatus.AUTHOR_UNCONFIRMED;
        };
    }

    static Parsed compatibleSender(Object sender, Style parent, String displayName, String trustedAccount) {
        var line = new Line();
        var parsed = new Parsed(line, trustedAccount == null ? ChatPresenter.InspectionSource.STRUCTURED_TEXT
                : ChatPresenter.InspectionSource.PLAYER);
        parsed.status = ChatPresenter.InspectionStatus.NAME_UNLOCATED;
        if (!line.argument(sender, parent) || line.text.length() > ServerChatFormat.MAX_ALIAS
                || !line.inspectionSafe() || !safeText(line.text.toString())) return parsed;
        String title = line.text.toString();
        var heading = ServerChatFormat.autoTitle(title, displayName);
        if (heading != null) parsed.author = heading.author();
        else if (!displayName.isEmpty() && title.equals(displayName)
                && title.chars().noneMatch(c -> "[](){}<>".indexOf(c) >= 0))
            parsed.author = new ServerChatFormat.Author(0, title.length(), -1);
        // With a validated UUID, an exact configured display name or the packet account can be decorated.
        String name = parsed.name();
        parsed.displayNameMatched = !displayName.isEmpty() && name.equals(displayName);
        if (trustedAccount != null && !parsed.displayNameMatched
                && !(Settings.isAccountName(name) && name.equalsIgnoreCase(trustedAccount))) {
            var account = ServerNameMatches.selfName(title, trustedAccount);
            parsed.author = account == null ? null : new ServerChatFormat.Author(account.start(), account.end(), -1);
        }
        line.senderStart = 0;
        parsed.headEnd = title.length();
        if (parsed.author != null) parsed.status = ChatPresenter.InspectionStatus.READY;
        return parsed;
    }

    private static Component compatible(Component displayed, ChatType.Bound bound, ServerChatFormat format,
                                        Settings settings, GameProfile local, ChatPresenter.Observation observation,
                                        ChatPresenter.InspectionProposal proposal) {
        if (bound != null && (excluded(bound) || excludedCompatibleKey(bound.chatType().value().chat().translationKey())))
            return excludedCompatible(displayed, observation, proposal, ChatPresenter.InspectionSource.STRUCTURED_TEXT);
        String own = format.selfDisplayName();
        var slots = PublicSlots.read(displayed, bound);
        if (slots != null) {
            Object sender = slots.senderArg(), body = slots.bodyArg();
            if (excludedPublicSender(sender, displayed.getStyle())) {
                ChatPresenter.note(observation, ChatPresenter.Reason.EXCLUDED_CHANNEL);
                if (proposal != null) proposal.fail(ChatPresenter.InspectionStatus.EXCLUDED, ChatPresenter.InspectionSource.STRUCTURED_TEXT);
                return displayed;
            }
            var parsed = compatibleSender(sender, displayed.getStyle(), own, null);
            if (parsed.name().isEmpty() && sender instanceof Component component) {
                // A rich/ambiguous sender can veto filtering, but cannot authorize a tag.
                var visible = new Line();
                if (!visible.visible(component, displayed.getStyle(), 0, new ArrayList<>()) || !visible.inspectionSafe())
                    return displayed;
                String head = visible.text.toString();
                if (!safeText(head)) return displayed;
                if (excludedCompatibleHead(head)) return excludedCompatible(displayed, observation, proposal, parsed.source);
                if (possibleCompatibleSelf(head, own, local, observation)) return displayed;
            }
            if (knownSelf(parsed.name(), own, local, observation, proposal)) {
                Settings.Tag tag = settings.tagFor(local.getId(), local.getName());
                if (tag != null && parsed.name().equals(own)) {
                    Component original = sender instanceof Component component ? component : Component.literal((String) sender);
                    Component decorated = parsed.decorate(original, tag);
                    if (decorated != original) sender = decorated;
                }
            } else body = slots.filter(displayed, settings, observation);
            if (body == null) {
                if (proposal != null) proposal.fail(ChatPresenter.InspectionStatus.HIDDEN, parsed.source);
                return null;
            }
            parsed.finishBody(proposal, body, displayed.getStyle());
            return slots.replace(displayed, sender, body);
        }
        if (bound != null) {
            // A bound line rejected by the slot reader must not be retried as generic visible text.
            ChatPresenter.note(observation, ChatPresenter.Reason.UNSUPPORTED_BODY);
            if (proposal != null) proposal.fail(ChatPresenter.InspectionStatus.UNSUPPORTED, ChatPresenter.InspectionSource.STRUCTURED_TEXT);
            return displayed;
        }

        // Keep the original author/decoration decision and its lazy, opaque-body handling.
        var prefix = new HeadingInput(displayed, true);
        var heading = ServerChatFormat.automatic(prefix, own);
        var source = ChatPresenter.InspectionSource.LITERAL_TEXT;
        var parsed = new Parsed(prefix.captured, source);
        parsed.status = ChatPresenter.InspectionStatus.NAME_UNLOCATED;
        if (heading != null) {
            if (excludedCompatibleHead(prefix.text.substring(heading.headStart(), heading.headEnd())))
                return excludedCompatible(displayed, observation, proposal, source);
            if (!prefix.safeHeading(heading.headEnd())) {
                ChatPresenter.note(observation, ChatPresenter.Reason.UNSUPPORTED_BODY);
                return displayed;
            }
            parsed.status = ChatPresenter.InspectionStatus.READY;
            parsed.author = heading.author();
            parsed.headStart = heading.headStart();
            parsed.headEnd = heading.headEnd();
            parsed.messageStart = heading.messageStart();
            String name = parsed.name();
            if (knownSelf(name, own, local, observation, proposal)) {
                parsed.finish(proposal, displayed, null, false);
                Settings.Tag tag = settings.tagFor(local.getId(), local.getName());
                return tag != null && name.equals(own) ? prefix.decorate(displayed, heading.author(), tag) : displayed;
            }
        }
        var line = new Line();
        var parts = new ArrayList<VisiblePart>();
        ChatPresenter.note(observation, ChatPresenter.Reason.UNSUPPORTED_BODY);
        if (!line.visible(displayed, Style.EMPTY, 0, parts) || !line.inspectionSafe() || !safeText(line.text.toString())) {
            if (proposal != null) proposal.fail(line.exceeded ? ChatPresenter.InspectionStatus.LIMIT_EXCEEDED
                    : ChatPresenter.InspectionStatus.UNSUPPORTED, source);
            return displayed;
        }
        String text = line.text.toString();
        int start;
        if (heading != null) {
            start = heading.headEnd() + 1;
            if (start < text.length() && text.charAt(start) == ' ') start++;
        } else {
            // Unlike tag identification, a visible fence does not depend on the shape or count of ranks.
            boolean angle = text.startsWith("<");
            int fence = angle ? text.indexOf('>') : firstColon(text);
            int from = angle ? 1 : 0;
            if (fence <= from || fence - from > ServerChatFormat.MAX_ALIAS || fence + 1 >= text.length()
                    || text.charAt(fence + 1) != ' ') {
                ChatPresenter.note(observation, ChatPresenter.Reason.TEMPLATE_MISMATCH);
                if (proposal != null) proposal.fail(ChatPresenter.InspectionStatus.BOUNDARY_FAILED, source);
                return displayed;
            }
            String head = text.substring(from, fence);
            if (excludedCompatibleHead(head)) return excludedCompatible(displayed, observation, proposal, source);
            if (!visibleChatHead(head)) return displayed;
            if (possibleCompatibleSelf(head, own, local, observation)) return displayed;
            start = fence + 2;
        }
        for (var part : parts) {
            if (part.start() < start && start < part.end() && !(part.component().getContents() instanceof PlainTextContents))
                return displayed; // Don't split open a translation and silently replace its original prefix contents.
        }
        Component filtered = line.visibleBody(start).filter(settings, displayed, observation);
        if (filtered == null) {
            if (proposal != null) proposal.fail(ChatPresenter.InspectionStatus.HIDDEN, source);
            return null;
        }
        parsed.finishBody(proposal, filtered == displayed ? text.substring(start) : filtered);
        if (filtered == displayed) return displayed;
        var output = Component.empty();
        for (int i = 0; i < parts.size();) {
            var part = parts.get(i);
            if (part.start() >= start) break;
            if (part.subtreeEnd() <= start) {
                output.append(part.component().copy().setStyle(part.style()));
                i = part.afterSubtree();
            } else {
                output.append(part.end() <= start ? part.component().plainCopy().setStyle(part.style())
                        : Component.literal(text.substring(part.start(), start)).setStyle(part.style()));
                i++;
            }
        }
        return output.append(filtered);
    }

    private record VisiblePart(Component component, Style style, int start, int end, int subtreeEnd, int afterSubtree) {}

    private static boolean visibleChatHead(String head) {
        if (head.indexOf('<') >= 0 || head.indexOf('>') >= 0 || head.codePoints().noneMatch(Character::isLetter)) return false;
        String opens = "[({【［（｛", closes = "])}】］）｝";
        for (int i = 0; i < opens.length(); i++)
            if (head.lastIndexOf(opens.charAt(i)) > head.lastIndexOf(closes.charAt(i))) return false;
        return true;
    }

    private static boolean possibleCompatibleSelf(String head, String own, GameProfile local,
                                                  ChatPresenter.Observation observation) {
        return ServerNameMatches.validProfile(local)
                && observed(containsClue(head, own, true) || containsClue(head, local.getName(), true),
                observation, ChatPresenter.Reason.SELF_OR_POSSIBLE_SELF);
    }

    private static Component excludedCompatible(Component displayed, ChatPresenter.Observation observation,
                                                ChatPresenter.InspectionProposal proposal, ChatPresenter.InspectionSource source) {
        ChatPresenter.note(observation, ChatPresenter.Reason.EXCLUDED_CHANNEL);
        if (proposal != null) proposal.fail(ChatPresenter.InspectionStatus.EXCLUDED, source);
        return displayed;
    }

    private static final java.util.regex.Pattern COMPATIBLE_NOTICE = java.util.regex.Pattern.compile(
            "(?iu).*(?:\\b(?:joined|left)(?: (?:the )?(?:lobby|game|server))?|(?:加入|进入|离开|退出)(?:了)?(?:大厅|游戏|服务器)?)");
    private static final java.util.regex.Pattern COMPATIBLE_CHANNEL_KEY = java.util.regex.Pattern.compile(
            "chat\\.type\\.(?:team|private|whisper|guild|system|notice|broadcast)(?:\\..*)?");

    private static boolean excludedCompatibleHead(String head) {
        return excludedTextHead(head) || COMPATIBLE_NOTICE.matcher(head.strip()).matches();
    }

    private static boolean excludedCompatibleKey(String key) {
        return excludedKey(key) || key.startsWith("multiplayer.player.") || COMPATIBLE_CHANNEL_KEY.matcher(key).matches();
    }

    private static boolean knownSelf(String name, String own, GameProfile local, ChatPresenter.Observation observation,
                                     ChatPresenter.InspectionProposal proposal) {
        if (name.isEmpty() || !ServerNameMatches.validProfile(local)) return false;
        boolean matchedDisplayName = name.equals(own);
        if (!matchedDisplayName && !(Settings.isAccountName(name) && name.equalsIgnoreCase(local.getName()))) return false;
        ChatPresenter.note(observation, ChatPresenter.Reason.SELF_OR_POSSIBLE_SELF);
        if (matchedDisplayName && proposal != null) proposal.detectSelf(local);
        return true;
    }

    static boolean excludedPublicSender(Object sender, Style parent) {
        var line = new Line();
        boolean read = sender instanceof Component component ? line.plain(component, parent, 0, ServerChatFormat.MAX_ALIAS)
                : sender instanceof String text && line.add(text, parent, ServerChatFormat.MAX_ALIAS);
        return read && line.inspectionSafe() && excludedTextHead(line.text.toString());
    }

    private static boolean excludedTextHead(String title) {
        String head = title.toLowerCase(java.util.Locale.ROOT).strip();
        for (String channel : List.of("from", "to", "whisper", "private", "pm", "dm", "party", "team", "guild",
                "party chat", "team chat", "guild chat", "announcement", "broadcast", "system", "notice", "server",
                "私聊", "私信", "密语", "队伍", "小队", "公会", "公告", "广播", "系统", "通知", "服务器")) {
            if (head.equals(channel) || head.startsWith(channel + " ") || head.contains("[" + channel + "]")
                    || head.contains("(" + channel + ")") || head.contains("{" + channel + "}")
                    || head.contains("【" + channel + "】") || head.contains("［" + channel + "］")) return true;
        }
        return false;
    }

    private static Component automatic(Component displayed, ChatType.Bound bound, ServerChatFormat format,
                                       Settings settings, GameProfile local, Collection<PlayerInfo> players,
                                       Minecraft minecraft, ChatPresenter.Observation observation,
                                       ChatPresenter.InspectionProposal proposal) {
        var parsed = Parsed.read(displayed, bound, format, null);
        if (parsed.status != ChatPresenter.InspectionStatus.READY) {
            ChatPresenter.note(observation, parsed.status == ChatPresenter.InspectionStatus.BOUNDARY_FAILED
                    ? ChatPresenter.Reason.TEMPLATE_MISMATCH : ChatPresenter.Reason.UNSUPPORTED_BODY);
            parsed.finish(proposal, displayed, bound, false);
            return displayed;
        }
        if (!ServerNameMatches.validProfile(local) || players == null) {
            if (proposal != null) proposal.fail(ChatPresenter.InspectionStatus.METADATA_UNKNOWN, parsed.source);
            return displayed;
        }
        String name = parsed.name();
        String identityTitle = autoMetadataWords(parsed.title(), format);
        if (ServerNameMatches.selfName(identityTitle, name) == null) {
            if (proposal != null) proposal.fail(ChatPresenter.InspectionStatus.IDENTITY_CONFLICT, parsed.source);
            return displayed;
        }
        if (name.equalsIgnoreCase(local.getName())) {
            ChatPresenter.note(observation, ChatPresenter.Reason.SELF_OR_POSSIBLE_SELF);
            var failure = autoSelfFailure(format, local, players, identityTitle, minecraft);
            if (failure != null) {
                ChatPresenter.note(observation, failure == ChatPresenter.InspectionStatus.METADATA_BUDGET
                        ? ChatPresenter.Reason.METADATA_BUDGET : failure == ChatPresenter.InspectionStatus.METADATA_UNKNOWN
                        ? ChatPresenter.Reason.METADATA_UNKNOWN : ChatPresenter.Reason.IDENTITY_DISPLAY_CONFLICT);
                if (proposal != null) proposal.fail(failure, parsed.source);
                return displayed;
            }
            Component output = displayed;
            Settings.Tag tag = settings.tagFor(local.getId(), local.getName());
            if (!format.autoLoginName().isEmpty() && format.autoLoginName().equalsIgnoreCase(local.getName()) && tag != null)
                output = parsed.decorate(displayed, tag);
            parsed.finish(proposal, output, bound, true);
            return output;
        }
        var author = otherAuthor(name, format, local, players, minecraft, observation, identityTitle);
        if (author == null) {
            if (proposal != null) proposal.fail(inspectionReason(observation), parsed.source);
            return displayed;
        }
        if (!parsed.line.safeForRules(displayed)) {
            if (proposal != null) proposal.fail(ChatPresenter.InspectionStatus.UNSUPPORTED, parsed.source);
            return displayed;
        }
        Component output = parsed.line.filter(displayed, bound, parsed.messageStart, settings, observation);
        parsed.finish(proposal, output, bound, false);
        return output;
    }

    /** Bounded original self-conflict guards with auto-only title projection, never dormant aliases. */
    private static ChatPresenter.InspectionStatus autoSelfFailure(ServerChatFormat format, GameProfile local,
                                             Collection<PlayerInfo> players, String slot, Minecraft minecraft) {
        if (!ServerNameMatches.validProfile(local) || players == null) return ChatPresenter.InspectionStatus.METADATA_UNKNOWN;
        if (ServerNameMatches.selfName(slot, local.getName()) == null) return ChatPresenter.InspectionStatus.IDENTITY_CONFLICT;
        var ids = new java.util.HashSet<java.util.UUID>();
        var accounts = new java.util.HashSet<String>();
        var budget = new MetadataBudget();
        int count = 0;
        for (PlayerInfo player : players) {
            if (++count > 4096) return ChatPresenter.InspectionStatus.METADATA_BUDGET;
            GameProfile other = player == null ? null : player.getProfile();
            if (!ServerNameMatches.validProfile(other)) return ChatPresenter.InspectionStatus.METADATA_UNKNOWN;
            if (!budget.charge(other.getName().length(), 0)) return ChatPresenter.InspectionStatus.METADATA_BUDGET;
            if (!ids.add(other.getId()) || !accounts.add(fold(other.getName()))) return ChatPresenter.InspectionStatus.IDENTITY_CONFLICT;
            if (local.getId().equals(other.getId())) {
                if (!local.getName().equalsIgnoreCase(other.getName())) return ChatPresenter.InspectionStatus.IDENTITY_CONFLICT;
                continue;
            }
            if (local.getName().equalsIgnoreCase(other.getName()) || LegacyText.containsAccountWord(slot, other.getName()))
                return ChatPresenter.InspectionStatus.IDENTITY_CONFLICT;
            Component display = minecraft == null ? player.getTabListDisplayName() : ServerNameMatches.tabDisplay(minecraft, player);
            if (display == null) continue;
            var measure = new MetadataRead(budget, false);
            if (!measure.read(display, 0) || !budget.charge(measure.characters, measure.nodes))
                return budget.exhausted ? ChatPresenter.InspectionStatus.METADATA_BUDGET : ChatPresenter.InspectionStatus.METADATA_UNKNOWN;
            String title = LegacyText.candidateTitle(display, Style.EMPTY);
            if (title == null) return ChatPresenter.InspectionStatus.METADATA_UNKNOWN;
            if (!budget.charge(title.length(), 0)) return ChatPresenter.InspectionStatus.METADATA_BUDGET;
            String projected = format.nameInTitle(title);
            String clues = autoMetadataWords(title, format);
            if (slot.equalsIgnoreCase(title) || LegacyText.containsAccountWord(clues, local.getName())
                    || projected != null && projected.equalsIgnoreCase(slot)) return ChatPresenter.InspectionStatus.IDENTITY_CONFLICT;
        }
        return null;
    }

    /** Only the explicitly recognized fixed rank is excluded from account-token vetoes. */
    private static String autoMetadataWords(String title, ServerChatFormat format) {
        if (format != null && !format.autoLayout()) return title;
        var heading = ServerChatFormat.autoTitle(title);
        return heading != null && heading.bedwars() ? title.substring(heading.nameStart()) : title;
    }

    private record Run(int start, int end, Style style) {}

    private static final class Line {
        final StringBuilder text = new StringBuilder();
        final ArrayList<Run> runs = new ArrayList<>();
        int nodes;
        boolean exceeded;
        int senderStart = -1, senderEnd, bodyStart;

        boolean read(Component component, ChatType.Bound bound, boolean includeBody) {
            if (component.getContents() instanceof PlainTextContents) return plain(component, Style.EMPTY, 0, MAX_TEXT);
            if (!(component.getContents() instanceof TranslatableContents translation) || !component.getSiblings().isEmpty()) return false;
            String key = translation.getKey();
            String fallback = translation.getFallback();
            if (excludedKey(key)) return false;
            int sender = 0, body = 1;
            Object[] args = translation.getArgs();
            if (args.length != 2) return false;
            if (bound == null) {
                if (!key.equals(PUBLIC_CHAT) || fallback != null) return false;
            } else {
                var decoration = bound.chatType().value().chat();
                var parameters = decoration.parameters();
                if (!key.equals(decoration.translationKey()) || parameters.size() != 2) return false;
                sender = parameters.indexOf(ChatTypeDecoration.Parameter.SENDER);
                body = parameters.indexOf(ChatTypeDecoration.Parameter.CONTENT);
                if (sender < 0 || body < 0 || args[sender] != bound.name()) return false;
            }

            // Trace only the translation's fixed literals; neither its sender nor its body is visited here.
            // A repeated, reordered or unrendered slot is unrecognizable and is left alone.
            String shape = publicShape(translation, sender, body);
            if (shape == null) return false;
            int s = shape.indexOf(SENDER_MARK);
            int b = shape.indexOf(BODY_MARK);
            if (s < 0 || b <= s || b != shape.length() - 1 || shape.lastIndexOf(SENDER_MARK) != s) return false;
            Style style = component.getStyle();
            if (!add(shape.substring(0, s), style, MAX_TEXT)) return false;
            senderStart = text.length();
            if (!argument(args[sender], style)) return false;
            senderEnd = text.length();
            if (!add(shape.substring(s + 1, b), style, MAX_TEXT)) return false;
            bodyStart = text.length();
            return !includeBody || argument(args[body], style);
        }

        private boolean argument(Object arg, Style style) {
            if (arg instanceof Component c) return plain(c, style, 1, MAX_TEXT);
            return arg instanceof String s && add(s, style, MAX_TEXT);
        }

        boolean plain(Component component, Style parent, int depth, int maxText) {
            // Bound the tree itself, not just non-empty visits; empty nested siblings can also be hostile.
            if (depth > MAX_DEPTH || ++nodes > MAX_NODES) { exceeded = true; return false; }
            if (!(component.getContents() instanceof PlainTextContents literal)) return false;
            Style style = component.getStyle().applyTo(parent);
            if (!add(literal.text(), style, maxText)) return false;
            for (Component child : component.getSiblings()) {
                if (!plain(child, style, depth + 1, maxText)) return false;
            }
            return true;
        }

        // The compatible reader records each node's own contents separately, so an intact rank can be copied back.
        boolean visible(Component component, Style parent, int depth, List<VisiblePart> parts) {
            if (!chargeVisible(depth, 1)) return false;
            var contents = component.getContents();
            if (!(contents instanceof PlainTextContents)
                    && (!(contents instanceof TranslatableContents translation) || !boundedTranslation(translation, depth, 1)))
                return false;
            Style style = component.getStyle().applyTo(parent);
            int start = text.length();
            if (component.plainCopy().<Boolean>visit((effective, value) -> add(value, effective, MAX_TEXT)
                    ? Optional.empty() : Optional.of(false), style).isPresent()) return false;
            int part = parts.size(), end = text.length();
            parts.add(null);
            for (Component child : component.getSiblings())
                if (!visible(child, style, depth + 1, parts)) return false;
            parts.set(part, new VisiblePart(component, style, start, end, text.length(), parts.size()));
            return true;
        }

        private boolean chargeVisible(int depth, int weight) {
            if (depth > MAX_DEPTH || weight > MAX_NODES - nodes) { exceeded = true; return false; }
            nodes += weight;
            return true;
        }

        private boolean boundedTranslation(TranslatableContents translation, int depth, int weight) {
            String key = translation.getKey(), fallback = translation.getFallback();
            var language = Language.getInstance();
            if (key.length() > ServerChatFormat.MAX_TEMPLATE || (fallback != null && fallback.length() > ServerChatFormat.MAX_TEMPLATE)
                    || excludedCompatibleKey(key) || language.getComponent(key) != null) return false;
            String template = language.getOrDefault(key, fallback == null ? key : fallback);
            if (template.length() > ServerChatFormat.MAX_TEMPLATE) return false;
            // A single component argument may be visited repeatedly. Bound even empty expanded trees.
            int uses = 0;
            for (int i = 0; i < template.length(); i++) if (template.charAt(i) == '%') uses++;
            int expanded = weight * Math.max(1, uses);
            for (Object arg : translation.getArgs()) {
                if (arg instanceof Component child) {
                    if (!boundedArgument(child, depth + 1, expanded)) return false;
                } else if (!chargeVisible(depth, weight) || (arg instanceof String value && value.length() > MAX_TEXT)) return false;
            }
            return true;
        }

        private boolean boundedArgument(Component component, int depth, int weight) {
            if (!chargeVisible(depth, weight)) return false;
            var contents = component.getContents();
            if (contents instanceof PlainTextContents plain) {
                if (plain.text().length() > MAX_TEXT) return false;
            } else if (!(contents instanceof TranslatableContents translation) || !boundedTranslation(translation, depth, weight)) return false;
            for (Component child : component.getSiblings())
                if (!boundedArgument(child, depth + 1, weight)) return false;
            return true;
        }

        private boolean add(String value, Style style, int maxText) {
            if (value.length() > maxText - text.length()) { exceeded = true; return false; }
            if (value.indexOf('§') >= 0 || value.codePoints().anyMatch(c -> c >= Character.MIN_SURROGATE && c <= Character.MAX_SURROGATE)) return false;
            if (!value.isEmpty()) {
                int start = text.length();
                text.append(value);
                runs.add(new Run(start, text.length(), style));
            }
            return true;
        }

        boolean inspectionSafe() {
            return runs.stream().noneMatch(run -> run.style().isObfuscated()
                    || (run.style().getHoverEvent() != null
                    && run.style().getHoverEvent().equals(FilterMask.FILTERED_STYLE.getHoverEvent())));
        }

        boolean safeForRules(Component original) {
            // Null interaction fields inherit from a translation's root. Do not let a sanitized
            // replacement silently regain that root's click/hover/insertion; keep such lines intact.
            Style root = original.getStyle();
            if (original.getContents() instanceof TranslatableContents
                    && (root.getClickEvent() != null || root.getHoverEvent() != null || root.getInsertion() != null)) return false;
            return runs.stream().noneMatch(run -> run.style().isObfuscated()
                    || (run.style().getHoverEvent() != null
                    && run.style().getHoverEvent().equals(FilterMask.FILTERED_STYLE.getHoverEvent())));
        }

        ChatPresenter.Body visibleBody(int start) {
            var body = new ChatPresenter.Body();
            for (Run run : runs) {
                int from = Math.max(start, run.start());
                if (from < run.end()) body.appendVisible(text.substring(from, run.end()), run.style());
            }
            return body;
        }

        Component filter(Component original, ChatType.Bound bound, int start, Settings settings, ChatPresenter.Observation observation) {
            Component filtered = visibleBody(start).filter(settings, original, observation);
            if (filtered == null || filtered == original) return filtered;
            if (original.getContents() instanceof TranslatableContents translation) {
                int body = bound == null ? 1 : bound.chatType().value().chat().parameters().indexOf(ChatTypeDecoration.Parameter.CONTENT);
                Object[] args = translation.getArgs().clone();
                args[body] = filtered;
                return MutableComponent.create(new TranslatableContents(translation.getKey(), translation.getFallback(), args))
                        .setStyle(original.getStyle());
            }
            var output = Component.empty();
            append(output, 0, start, null);
            return output.append(filtered);
        }

        Component decorate(Component original, int start, int end, Settings.Tag tag, TextColor nameColor) {
            var before = LegacyText.render(tag.prefix(), Style.EMPTY);
            var after = LegacyText.render(tag.suffix(), Style.EMPTY);
            if (nameColor == null && before.getSiblings().isEmpty() && after.getSiblings().isEmpty()) return original;
            var output = Component.empty();
            append(output, 0, start, null);
            if (!before.getSiblings().isEmpty()) output.append(before).append(" ");
            append(output, start, end, nameColor);
            if (!after.getSiblings().isEmpty()) output.append(" ").append(after);
            append(output, end, text.length(), null);
            return output;
        }

        private void append(MutableComponent output, int from, int to, TextColor color) {
            for (Run run : runs) {
                if (run.start >= to) break;
                int start = Math.max(from, run.start), end = Math.min(to, run.end);
                if (start < end) output.append(Component.literal(text.substring(start, end))
                        .setStyle(color == null ? run.style : run.style.withColor(color)));
            }
        }
    }
}
