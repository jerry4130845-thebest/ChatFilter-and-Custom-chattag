package dev.chatfilter.chattag.client;

import com.mojang.authlib.GameProfile;
import dev.chatfilter.chattag.core.RuleEngine;
import dev.chatfilter.chattag.core.ServerChatFormat;
import dev.chatfilter.chattag.core.Settings;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.PlayerInfo;
import net.minecraft.network.chat.ChatType;
import net.minecraft.network.chat.ChatTypeDecoration;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.FilterMask;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.network.chat.PlayerChatMessage;
import net.minecraft.network.chat.Style;
import net.minecraft.network.chat.contents.PlainTextContents;
import net.minecraft.network.chat.contents.TranslatableContents;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.UUID;

public final class ChatPresenter {
    private ChatPresenter() {}

    enum Route { PLAYER, SYSTEM, DISGUISED }
    enum Reason {
        NOT_OBSERVED, NO_CONNECTION, RULES_DISABLED, NO_TEMPLATE, TEMPLATE_MISMATCH,
        AUTHOR_UNCONFIRMED, SELF_OR_POSSIBLE_SELF, IDENTITY_DISPLAY_CONFLICT,
        METADATA_UNKNOWN, METADATA_BUDGET, EXCLUDED_CHANNEL, UNSUPPORTED_BODY,
        NO_MATCH, MODIFIED, HIDDEN
    }

    /** Pure, separately loadable counters: no Minecraft, settings, event bus or payloads. */
    static final class DiagnosticState {
        private final long[] entries = new long[3];
        private final long[] counts = new long[3 * Reason.values().length];
        private final Reason[] last = new Reason[3];
        DiagnosticState() { reset(); }
        void reset() {
            java.util.Arrays.fill(entries, 0);
            java.util.Arrays.fill(counts, 0);
            java.util.Arrays.fill(last, Reason.NOT_OBSERVED);
        }
        private static long increment(long n) { return n == Long.MAX_VALUE ? n : n + 1; }
        void record(Route route, Reason reason) {
            if (reason == Reason.NOT_OBSERVED) return;
            int r = route.ordinal(), index = r * Reason.values().length + reason.ordinal();
            entries[r] = increment(entries[r]);
            counts[index] = increment(counts[index]);
            last[r] = reason;
        }
        DiagnosticSnapshot snapshot(boolean connected, int enabledRules) {
            return new DiagnosticSnapshot(entries, counts, last, connected, enabledRules);
        }
    }

    static final class DiagnosticSnapshot {
        private final long[] entries, counts;
        private final Reason[] last;
        private final boolean connected;
        private final int enabledRules;
        DiagnosticSnapshot(long[] entries, long[] counts, Reason[] last, boolean connected, int enabledRules) {
            this.entries = entries.clone();
            this.counts = counts.clone();
            this.last = last.clone();
            this.connected = connected;
            this.enabledRules = enabledRules;
        }
        long entries(Route route) { return entries[route.ordinal()]; }
        long count(Route route, Reason reason) { return counts[route.ordinal() * Reason.values().length + reason.ordinal()]; }
        Reason last(Route route) { return last[route.ordinal()]; }
        boolean connected() { return connected; }
        int enabledRules() { return enabledRules; }
        long[] entries() { return entries.clone(); }
        long[] counts() { return counts.clone(); }
        Reason[] last() { return last.clone(); }
    }

    /** One terminal decision, passed only enum/bool values, never any chat/identity object. */
    static final class Observation {
        private Reason reason = Reason.UNSUPPORTED_BODY;
        private final boolean connected, enabled;
        Observation(boolean connected, boolean enabled) { this.connected = connected; this.enabled = enabled; }
        void note(Reason next) { reason = next; }
        Reason terminal() { return !connected ? Reason.NO_CONNECTION : !enabled ? Reason.RULES_DISABLED : reason; }
    }

    static void note(Observation observation, Reason reason) { if (observation != null) observation.note(reason); }
    private static boolean observed(boolean value, Observation observation, Reason reason) {
        if (value) note(observation, reason);
        return value;
    }

    /** Only this lazy holder touches the client. Retains a weak, opaque connection identity only. */
    static final class Diagnostics {
        private static final DiagnosticState STATE = new DiagnosticState();
        private static java.lang.ref.WeakReference<net.minecraft.client.multiplayer.ClientPacketListener> connection =
                new java.lang.ref.WeakReference<>(null);
        private static boolean registered;
        private static void clear() { STATE.reset(); connection.clear(); }
        private static boolean refresh() {
            if (!registered) {
                net.neoforged.neoforge.common.NeoForge.EVENT_BUS.addListener(
                        net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent.LoggingIn.class, event -> clear());
                net.neoforged.neoforge.common.NeoForge.EVENT_BUS.addListener(
                        net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent.LoggingOut.class, event -> clear());
                registered = true;
            }
            var minecraft = Minecraft.getInstance();
            var current = minecraft == null ? null : minecraft.getConnection();
            if (current == null || current != connection.get()) {
                STATE.reset();
                connection = new java.lang.ref.WeakReference<>(current);
            }
            return current != null;
        }
        private static int enabledRules() {
            int count = 0;
            for (var rule : ClientFeatures.settings().rules()) if (rule.enabled()) count++;
            return count;
        }
        static Observation begin() { return new Observation(refresh(), enabledRules() != 0); }
        static void finish(Route route, Observation observation) { STATE.record(route, observation.terminal()); }
        static DiagnosticSnapshot snapshot() {
            boolean connected = refresh();
            return STATE.snapshot(connected, enabledRules());
        }
    }

    static Reason inspectionDecision(Observation observation) { return observation.reason; }

    public enum InspectionStatus {
        NOT_OBSERVED, READY, NAME_UNLOCATED, UNCONFIGURED, BOUNDARY_FAILED, LIMIT_EXCEEDED, UNSUPPORTED,
        EXCLUDED, AUTHOR_UNCONFIRMED, IDENTITY_CONFLICT, METADATA_UNKNOWN, METADATA_BUDGET, HIDDEN
    }
    public enum InspectionSource { NONE, PLAYER, STRUCTURED_TEXT, LITERAL_TEXT }

    /** Immutable, bounded current display only. No runtime/client reference in this pure schema. */
    public record InspectionSnapshot(InspectionStatus status, InspectionSource source, String rankLeft,
                                     String rankRight, String name, String message, boolean nameLocated,
                                     boolean bodyLocated, boolean truncated) {
        public InspectionSnapshot {
            if (status == null || source == null) throw new IllegalArgumentException("invalid inspection state");
            if (status == InspectionStatus.HIDDEN || status == InspectionStatus.NOT_OBSERVED) {
                rankLeft = rankRight = name = message = "";
                nameLocated = bodyLocated = truncated = false;
            } else if (!safe(rankLeft) || !safe(rankRight) || !safe(name) || !safe(message)) {
                status = InspectionStatus.UNSUPPORTED;
                rankLeft = rankRight = name = message = "";
                nameLocated = bodyLocated = truncated = false;
            } else {
                truncated |= rankLeft.length() > 64 || rankRight.length() > 64 || name.length() > 64 || message.length() > 2048;
                rankLeft = prefix(rankLeft, 64);
                rankRight = prefix(rankRight, 64);
                name = prefix(name, 64);
                message = prefix(message, 2048);
            }
        }
        private static boolean safe(String text) {
            return text != null && text.codePoints().noneMatch(cp -> cp == '§' || cp == 0x2028 || cp == 0x2029
                    || Character.isISOControl(cp) || Character.getType(cp) == Character.FORMAT
                    || Character.getType(cp) == Character.SURROGATE);
        }
        private static String prefix(String value, int cap) {
            int end = Math.min(cap, value.length());
            if (end > 0 && end < value.length() && Character.isHighSurrogate(value.charAt(end - 1))) end--;
            return value.substring(0, end);
        }
        static InspectionSnapshot empty(InspectionStatus status, InspectionSource source) {
            return new InspectionSnapshot(status, source, "", "", "", "", false, false, false);
        }
    }

    /** One immutable value, replacement on every observation, no message history. */
    public static final class InspectionState {
        private InspectionSnapshot current = InspectionSnapshot.empty(InspectionStatus.NOT_OBSERVED, InspectionSource.NONE);
        public void reset() { current = InspectionSnapshot.empty(InspectionStatus.NOT_OBSERVED, InspectionSource.NONE); }
        public void replace(InspectionSnapshot next) { current = java.util.Objects.requireNonNull(next); }
        public InspectionSnapshot snapshot() { return current; }
    }

    /** Call-local proposal. Never stored in the lazy runtime holder. */
    static final class InspectionProposal {
        private final Object scope = Inspection.scope;
        private InspectionSnapshot value;
        private DetectedSelf self;
        InspectionProposal(InspectionSource source) { fail(InspectionStatus.UNSUPPORTED, source); }
        void fail(InspectionStatus status, InspectionSource source) { value = InspectionSnapshot.empty(status, source); }
        void set(InspectionSnapshot next) { value = next; }
        void detectSelf(GameProfile profile) { self = new DetectedSelf(profile.getId(), profile.getName()); }
        Presentation presentation(Component output) { return new Presentation(output, value, self, scope); }
    }

    record DetectedSelf(UUID id, String account) {}

    /** Only this short-lived result carries the actual Component to a HUD wrapper. */
    public static final class Presentation {
        private final Component component;
        private final InspectionSnapshot inspection;
        private final DetectedSelf self;
        private final Object scope;

        public Presentation(Component component, InspectionSnapshot inspection) {
            this(component, inspection, null, Inspection.scope);
        }

        private Presentation(Component component, InspectionSnapshot inspection, DetectedSelf self, Object scope) {
            this.component = component;
            this.inspection = inspection;
            this.self = self;
            this.scope = scope;
        }

        public Component component() { return component; }
        public InspectionSnapshot inspection() { return inspection; }
    }

    private static final class Inspection {
        private static final InspectionState STATE = new InspectionState();
        private static java.lang.ref.WeakReference<Object> connection = new java.lang.ref.WeakReference<>(null);
        private static boolean registered;
        private static DetectedSelf self;
        private static Object scope = new Object();
        private static void clear() { STATE.reset(); self = null; scope = new Object(); connection.clear(); }
        private static Object refresh() {
            if (!registered) {
                net.neoforged.neoforge.common.NeoForge.EVENT_BUS.addListener(
                        net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent.LoggingIn.class, event -> clear());
                net.neoforged.neoforge.common.NeoForge.EVENT_BUS.addListener(
                        net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent.LoggingOut.class, event -> clear());
                registered = true;
            }
            var minecraft = Minecraft.getInstance();
            var listener = minecraft == null ? null : minecraft.getConnection();
            Object current = listener == null || !listener.getConnection().isConnected() ? null : listener;
            if (current == null || current != connection.get()) {
                STATE.reset();
                self = null;
                scope = new Object();
                connection = new java.lang.ref.WeakReference<>(current);
            }
            return current;
        }
    }

    public static InspectionSnapshot inspectionSnapshot() { Inspection.refresh(); return Inspection.STATE.snapshot(); }
    static DetectedSelf detectedSelf() { Inspection.refresh(); return Inspection.self; }
    public static void beginInspection(Object expected) { Inspection.refresh(); }
    public static void commitInspection(Object expected, Presentation result) {
        Object current = Inspection.refresh();
        if (expected != null && current == expected && result.scope == Inspection.scope) {
            Inspection.STATE.replace(result.inspection());
            if (result.component() != null && result.self != null) Inspection.self = result.self;
        }
    }
    static void clearInspectionAfterSave() { Inspection.clear(); }

    static boolean isOrdinaryChat(ChatType.Bound bound) {
        if (!bound.chatType().is(ChatType.CHAT) || bound.targetName().isPresent()) return false;
        ChatTypeDecoration decoration = bound.chatType().value().chat();
        return decoration.translationKey().equals("chat.type.text") && decoration.parameters().equals(List.of(
                ChatTypeDecoration.Parameter.SENDER, ChatTypeDecoration.Parameter.CONTENT));
    }

    // A null return suppresses only the HUD addition.
    public static Component present(Settings settings, ChatType.Bound bound, PlayerChatMessage message,
                                    GameProfile profile, UUID localId, Component displayed,
                                    LocalChatStyle localStyle, long echoToken) {
        return prepare(settings, bound, message, profile, localId, displayed, localStyle, echoToken).component();
    }

    public static Presentation prepare(Settings settings, ChatType.Bound bound, PlayerChatMessage message,
                                       GameProfile profile, UUID localId, Component displayed,
                                       LocalChatStyle localStyle, long echoToken) {
        var observation = Diagnostics.begin();
        var proposal = new InspectionProposal(InspectionSource.NONE);
        try {
            ServerChatFormat format = null;
            Minecraft minecraft = Minecraft.getInstance();
            Collection<PlayerInfo> players = List.of();
            if (localId != null && profile != null && !settings.serverFormats().isEmpty()) {
                if (minecraft != null && minecraft.getConnection() != null) {
                    format = settings.serverFormatFor(ServerChatTags.currentAddress(minecraft));
                    if (format != null && format.selfDisplayName() == null) players = minecraft.getConnection().getOnlinePlayers();
                }
            }
            Component result = present(settings, bound, message, profile, localId, displayed, localStyle,
                    echoToken, format, players, minecraft, observation, proposal);
            if (result == null) proposal.fail(InspectionStatus.HIDDEN, InspectionSource.PLAYER);
            return proposal.presentation(result);
        } finally {
            Diagnostics.finish(Route.PLAYER, observation);
        }
    }

    public static Component present(Settings settings, ChatType.Bound bound, PlayerChatMessage message,
                                    GameProfile profile, UUID localId, Component displayed,
                                    LocalChatStyle localStyle, long echoToken, ServerChatFormat format) {
        return present(settings, bound, message, profile, localId, displayed, localStyle, echoToken, format, List.of(), null);
    }

    static Component present(Settings settings, ChatType.Bound bound, PlayerChatMessage message,
                             GameProfile profile, UUID localId, Component displayed, LocalChatStyle localStyle,
                             long echoToken, ServerChatFormat format, Collection<PlayerInfo> players, Minecraft minecraft) {
        return present(settings, bound, message, profile, localId, displayed, localStyle, echoToken, format, players, minecraft, null, null);
    }

    private static Component present(Settings settings, ChatType.Bound bound, PlayerChatMessage message,
                                     GameProfile profile, UUID localId, Component displayed, LocalChatStyle localStyle,
                                     long echoToken, ServerChatFormat format, Collection<PlayerInfo> players, Minecraft minecraft,
                                     Observation observation, InspectionProposal proposal) {
        if (proposal != null) proposal.fail(InspectionStatus.IDENTITY_CONFLICT, InspectionSource.NONE);
        note(observation, Reason.AUTHOR_UNCONFIRMED);
        if (!ServerNameMatches.validProfile(profile) || !profile.getId().equals(message.sender())) return displayed;
        if (observed(ServerChatTags.excluded(bound), observation, Reason.EXCLUDED_CHANNEL)) {
            if (proposal != null) proposal.fail(InspectionStatus.EXCLUDED, InspectionSource.PLAYER);
            return displayed;
        }
        if (observed(message.isFullyFiltered(), observation, Reason.UNSUPPORTED_BODY)) {
            if (proposal != null) proposal.fail(InspectionStatus.UNSUPPORTED, InspectionSource.PLAYER);
            return displayed;
        }
        if (proposal != null) proposal.fail(InspectionStatus.IDENTITY_CONFLICT, InspectionSource.PLAYER);
        boolean self = profile.getId().equals(localId);
        if (self && minecraft != null && (minecraft.getConnection() == null
                || !profile.getId().equals(minecraft.getConnection().getLocalGameProfile().getId())
                || !profile.getName().equalsIgnoreCase(minecraft.getConnection().getLocalGameProfile().getName()))) return displayed;
        note(observation, self ? Reason.SELF_OR_POSSIBLE_SELF : Reason.UNSUPPORTED_BODY);
        boolean ordinary = isOrdinaryChat(bound);
        ChatTypeDecoration decoration = bound.chatType().value().chat();
        // The validated player packet supplies the identity. Use the server's explicit SENDER slot,
        // not a name found in the message text. Command/targeted chat still keeps its original name.
        if (observed(!canTagPlayerChat(bound, decoration), observation, Reason.EXCLUDED_CHANNEL)) {
            if (proposal != null) proposal.fail(InspectionStatus.EXCLUDED, InspectionSource.PLAYER);
            return displayed;
        }
        if (proposal != null) proposal.fail(InspectionStatus.UNSUPPORTED, InspectionSource.PLAYER);
        if (!(displayed.getContents() instanceof TranslatableContents translation)
                || !translation.getKey().equals(decoration.translationKey())) return displayed;
        var parameters = decoration.parameters();
        int senderSlot = parameters.indexOf(ChatTypeDecoration.Parameter.SENDER);
        int bodySlot = parameters.indexOf(ChatTypeDecoration.Parameter.CONTENT);
        Object[] args = translation.getArgs();
        if (args.length != parameters.size() || !(args[senderSlot] instanceof Component sender)
                || !sender.equals(bound.name())) return displayed;

        // Compatibility projects SENDER and CONTENT independently; legacy rows keep the old full-line projection.
        boolean requestedCompatibility = format != null && format.selfDisplayName() != null;
        var slots = requestedCompatibility ? ServerChatTags.PublicSlots.read(displayed, bound) : null;
        if (requestedCompatibility && !ordinary && slots == null) return displayed;
        boolean compatibility = slots != null;
        if (compatibility && ServerChatTags.excludedPublicSender(sender, displayed.getStyle())) {
            note(observation, Reason.EXCLUDED_CHANNEL);
            if (proposal != null) proposal.fail(InspectionStatus.EXCLUDED, InspectionSource.PLAYER);
            return displayed;
        }
        var parsed = compatibility ? ServerChatTags.compatibleSender(sender, displayed.getStyle(),
                self ? format.selfDisplayName() : "", profile.getName())
                : ServerChatTags.Parsed.read(displayed, bound, requestedCompatibility ? null : format, profile.getName());
        if (compatibility && self && parsed.displayNameMatched && proposal != null) proposal.detectSelf(profile);
        Object bodyArg = args[bodySlot];
        Object newBody = bodyArg;
        // Keep the existing mask and self-echo handling; only the unmasked compatibility route changes.
        boolean partial = !message.filterMask().isEmpty();
        if (ordinary && translation.getFallback() == null
                && bodyArg instanceof Component body) {
            if (!self && (partial ? isVanillaMaskedBody(body) : body.equals(message.decoratedContent()))) {
                var view = new Body();
                if (view.flatten(body, Style.EMPTY, false, 0) && (!partial || !view.barriers.isEmpty())) {
                    var result = RuleEngine.apply(settings.rules(), view.text.toString(), view.barriers);
                    note(observation, result.hidden() ? Reason.HIDDEN : result.edits().isEmpty() ? Reason.NO_MATCH : Reason.MODIFIED);
                    if (result.hidden()) return null;
                    if (!result.edits().isEmpty()) newBody = view.apply(result.edits());
                }
            } else if (self && localStyle != null && echoToken != 0 && !partial && message.unsignedContent() == null
                    && displayed.equals(bound.decorate(Component.literal(message.signedContent())))) {
                Component styled = localStyle.take(echoToken, message.signedContent());
                if (styled != null) newBody = styled;
            }
        }
        // Custom public player chat still needs an explicit per-server layout and verified
        // SENDER/CONTENT boundaries. Never rebuild a masked body from signedContent.
        if (compatibility && !ordinary && !self && !partial) {
            newBody = slots.filter(displayed, settings, observation);
            if (newBody == null) return null;
        } else if (!compatibility && !ordinary && !self && localId != null && !observed(format == null, observation, Reason.NO_TEMPLATE)
                && !partial && bodyArg instanceof Component body) {
            if (format.autoLayout()) {
                if ((parsed.status == InspectionStatus.READY || parsed.status == InspectionStatus.NAME_UNLOCATED)
                        && parsed.rulesSafe(displayed)) newBody = parsed.filterBody(settings, body, observation);
            } else newBody = ServerChatTags.filterTrustedBody(displayed, bound, format, settings, body, observation);
            if (newBody == null) return null;
        }

        Component newSender = sender;
        // UUID/profile validation above authenticates this player, independently of the server template.
        // The uncleaned SENDER alone supplies offsets; CONTENT and diagnostic TAB titles never do.
        Settings.Tag tag = settings.tagFor(profile.getId(), profile.getName());
        if (tag != null && Settings.isAccountName(profile.getName())) {
            Component matched = compatibility ? parsed.decorate(sender, tag)
                    : !requestedCompatibility && format != null && format.autoLayout()
                            ? parsed.decorateSender(sender, tag, displayed.getStyle())
                            : LegacyText.decorateAccountName(sender, profile.getName(), tag, displayed.getStyle());
            if (matched == null && !requestedCompatibility && self && format != null && !format.autoLayout() && !format.looseSelfAuthor()) {
                // Explicit old strict alias/owner compatibility, not a generic whole-title fallback.
                matched = localId.equals(format.matchOwner())
                        ? LegacyText.decorateMatchedName(sender, profile.getName(), format, tag, displayed.getStyle())
                        : LegacyText.decorateStrictAlias(sender, profile.getName(), format, tag, displayed.getStyle());
            }
            if (matched != null) newSender = matched;
        }
        if (compatibility) {
            parsed.finishBody(proposal, newBody, displayed.getStyle());
            return slots.replace(displayed, newSender, newBody);
        }
        parsed.finishBody(proposal, newBody);
        if (newSender == sender && newBody == bodyArg) return displayed;
        Object[] updated = args.clone();
        updated[senderSlot] = newSender;
        updated[bodySlot] = newBody;
        MutableComponent output = MutableComponent.create(new TranslatableContents(translation.getKey(), translation.getFallback(), updated))
                .setStyle(displayed.getStyle());
        displayed.getSiblings().forEach(output::append);
        return output;
    }

    private static boolean canTagPlayerChat(ChatType.Bound bound, ChatTypeDecoration decoration) {
        var type = bound.chatType();
        if (type.is(ChatType.SAY_COMMAND) || type.is(ChatType.EMOTE_COMMAND)
                || type.is(ChatType.MSG_COMMAND_INCOMING) || type.is(ChatType.MSG_COMMAND_OUTGOING)
                || type.is(ChatType.TEAM_MSG_COMMAND_INCOMING) || type.is(ChatType.TEAM_MSG_COMMAND_OUTGOING)) return false;
        String key = decoration.translationKey();
        if (key.equals("chat.type.announcement") || key.equals("chat.type.emote")
                || key.startsWith("commands.message.") || key.startsWith("chat.type.team.")) return false;
        var slots = decoration.parameters();
        return slots.size() == 2 && slots.contains(ChatTypeDecoration.Parameter.SENDER)
                && slots.contains(ChatTypeDecoration.Parameter.CONTENT);
    }

    private static boolean isVanillaMaskedBody(Component body) {
        if (!(body.getContents() instanceof PlainTextContents root) || !root.text().isEmpty()
                || !body.getStyle().isEmpty()) return false;
        for (Component part : body.getSiblings()) {
            if (!(part.getContents() instanceof PlainTextContents literal) || !part.getSiblings().isEmpty()) return false;
            if (FilterMask.FILTERED_STYLE.equals(part.getStyle())) {
                if (literal.text().isEmpty() || !literal.text().chars().allMatch(c -> c == '#')) return false;
            } else if (!part.getStyle().isEmpty()) return false;
        }
        return true;
    }

    private record Span(int start, int end, Style style) {}

    static final class Body {
        final StringBuilder text = new StringBuilder();
        final List<Span> spans = new ArrayList<>();
        final List<RuleEngine.Range> barriers = new ArrayList<>();

        // Only ServerChatTags' bounded, plain, non-obfuscated visible runs enter this path.
        void appendVisible(String value, Style style) {
            if (value.isEmpty()) return;
            int start = text.length();
            text.append(value);
            spans.add(new Span(start, text.length(), style));
        }

        Component filter(Settings settings, Component unchanged) { return filter(settings, unchanged, null); }

        Component filter(Settings settings, Component unchanged, Observation observation) {
            var result = RuleEngine.apply(settings.rules(), text.toString(), barriers);
            note(observation, result.hidden() ? Reason.HIDDEN : result.edits().isEmpty() ? Reason.NO_MATCH : Reason.MODIFIED);
            return result.hidden() ? null : result.edits().isEmpty() ? unchanged : apply(result.edits());
        }

        boolean flatten(Component component, Style parent, boolean protectedText, int depth) {
            // Unknown content or embedded raw legacy codes: leave the whole message alone.
            if (depth > 64 || !(component.getContents() instanceof PlainTextContents literal)
                    || literal.text().indexOf('§') >= 0) return false;
            Style own = component.getStyle();
            Style style = own.applyTo(parent);
            protectedText |= FilterMask.FILTERED_STYLE.equals(own);
            if (!literal.text().isEmpty()) {
                int start = text.length();
                text.append(literal.text());
                spans.add(new Span(start, text.length(), style));
                if (protectedText) barriers.add(new RuleEngine.Range(start, text.length()));
            }
            for (Component sibling : component.getSiblings()) {
                if (!flatten(sibling, style, protectedText, depth + 1)) return false;
            }
            return true;
        }

        Component apply(List<RuleEngine.Edit> edits) {
            MutableComponent output = Component.empty();
            int cursor = 0;
            int spanIndex = 0;
            for (RuleEngine.Edit edit : edits) {
                spanIndex = appendOriginal(output, cursor, edit.start(), spanIndex);
                if (!edit.text().isEmpty()) {
                    Style style = spans.get(spanIndex).style().withClickEvent(null).withHoverEvent(null).withInsertion(null);
                    output.append(Component.literal(edit.text()).setStyle(style));
                }
                cursor = edit.end();
            }
            appendOriginal(output, cursor, text.length(), spanIndex);
            return output;
        }

        private int appendOriginal(MutableComponent output, int from, int to, int i) {
            while (i < spans.size()) {
                Span span = spans.get(i);
                if (span.start() >= to) break;
                int start = Math.max(from, span.start());
                int end = Math.min(to, span.end());
                if (start < end) output.append(Component.literal(text.substring(start, end)).setStyle(span.style()));
                if (span.end() > to) break;
                i++;
            }
            return i;
        }
    }
}
