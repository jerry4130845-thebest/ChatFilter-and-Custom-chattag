package dev.chatfilter.chattag.client;

import dev.chatfilter.chattag.core.FilterBook;
import dev.chatfilter.chattag.core.FormatCodes;
import dev.chatfilter.chattag.core.RuleEngine;
import dev.chatfilter.chattag.core.ServerChatFormat;
import dev.chatfilter.chattag.core.ServerChatFormat.AutoGgSettings;
import dev.chatfilter.chattag.core.Settings;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.components.MultiLineEditBox;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.components.events.GuiEventListener;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.inventory.tooltip.BelowOrAboveWidgetTooltipPositioner;
import net.minecraft.client.gui.screens.inventory.tooltip.ClientTooltipPositioner;
import net.minecraft.client.gui.screens.inventory.tooltip.MenuTooltipPositioner;
import net.minecraft.locale.Language;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.Style;
import net.minecraft.util.FormattedCharSequence;
import org.lwjgl.system.MemoryStack;
import org.lwjgl.util.tinyfd.TinyFileDialogs;

import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.function.Consumer;
import java.util.function.ToIntFunction;

final class SettingsScreen extends Screen {
    private static final String KEY = "chatfilter_chattag.";
    private static final int MIN_WIDTH = 300;
    private static final int MIN_HEIGHT = 240;
    private static final int GAP = 4;
    private static final int CONTROL_HEIGHT = 18;
    private static final int PAGE_BUTTON_WIDTH = 78;
    private static final int ROW_TOP = 76;
    private static final int ROW_HEIGHT = 16;
    private static final int ROW_STEP = 18;
    private static final int AUTO_GG_SAMPLE_LIMIT = 4096;
    private static final int SERVER_POSITION_WIDTH = 60;
    private final Screen parent;
    private final ClientConfigStore store;
    private final List<RuleDraft> rules = new ArrayList<>();
    private final List<TagDraft> tags = new ArrayList<>();
    private final List<FieldLabel> labels = new ArrayList<>();
    private final List<LiteralHint> literalHints = new ArrayList<>();
    private final List<ServerDraft> servers = new ArrayList<>();
    private Page page = Page.RULES;
    private int ruleIndex;
    private int tagIndex;
    private int serverIndex;
    private boolean autoGgOpen;
    private int left;
    private int formWidth;
    private int rowsPerPage;
    private boolean stackedPreview;
    private String sample = "LLLL!!!";
    private Component status;
    private boolean statusError;
    private Component before;
    private Component after;
    private EditBox prefixBox;
    private EditBox suffixBox;
    private EditBox nameColorBox;
    private EditBox spaceActivatedColorBox;
    private RuleRowButton selectedRow;
    // Inert fields required only by the exact-preserved independent diagnostics return block.
    private Button candidateButton;
    private final List<ServerNameMatches.Candidate> candidates = List.of();
    private int candidateIndex;
    private Button diagnosticButton;
    private Button selfTagButton;

    SettingsScreen(Screen parent, ClientConfigStore store) {
        super(tr("title"));
        this.parent = parent;
        this.store = store;
        store.settings().rules().forEach(r -> rules.add(new RuleDraft(r)));
        store.settings().tags().forEach(t -> tags.add(new TagDraft(t.account(), t.prefix(), t.suffix(), t.nameColor())));
        store.settings().serverFormats().forEach(f -> servers.add(new ServerDraft(f)));
    }

    @Override
    protected void init() {
        labels.clear();
        literalHints.clear();
        spaceActivatedColorBox = null;
        prefixBox = suffixBox = nameColorBox = null;
        selectedRow = null;
        candidateButton = null;
        formWidth = Math.max(0, Math.min(width - 12, 600));
        left = (width - formWidth) / 2;
        diagnosticButton = selfTagButton = null;
        if (formWidth >= 24 && height >= 48) {
            int diagnosticWidth = Math.min(112, Math.max(24, formWidth / 3));
            diagnosticButton = addRenderableWidget(new NavigationButton(left + formWidth - diagnosticWidth, 0,
                    diagnosticWidth, 14, tr("button.diagnostics"), () -> minecraft.setScreen(new DiagnosticScreen(this))));
        }
        if (!fitsEditor()) {
            if (formWidth > 0 && height >= 24) button("cancel", left, height - 24, formWidth, this::onClose);
            return;
        }

        int half = (formWidth - GAP) / 2;
        int tab = (formWidth - 2 * GAP) / 3;
        button("rules", left, 16, tab, () -> page(Page.RULES)).active = page != Page.RULES;
        button("tags", left + tab + GAP, 16, tab, () -> page(Page.TAGS)).active = page != Page.TAGS;
        button("servers", left + 2 * (tab + GAP), 16, formWidth - 2 * (tab + GAP),
                () -> page(Page.SERVERS)).active = page != Page.SERVERS;
        switch (page) {
            case RULES -> initRules();
            case TAGS -> initTags();
            case SERVERS -> initServers();
        }

        Button save = button("save", left, height - 24, half, this::save);
        if (store.loadError() != null) {
            save.active = false;
            save.setTooltip(Tooltip.create(tr("load_error")));
        }
        button("cancel", left + half + GAP, height - 24, half, this::onClose);
        updatePreview();
    }

    private boolean fitsEditor() { return width >= MIN_WIDTH && height >= MIN_HEIGHT; }

    private void initRules() {
        int bookWidth = Math.max(108, formWidth / 3);
        int cell = (formWidth - bookWidth - 4 * GAP) / 4;
        button("add", left, 36, cell, this::add).active = rules.size() < Settings.MAX_RULES;
        button("delete", left + cell + GAP, 36, cell, this::delete).active = !rules.isEmpty();
        button("up", left + 2 * (cell + GAP), 36, cell, () -> move(-1)).active = ruleIndex > 0;
        button("down", left + 3 * (cell + GAP), 36, cell, () -> move(1)).active = ruleIndex + 1 < rules.size();
        button("add_book", left + formWidth - bookWidth, 36, bookWidth, this::chooseBook)
                .setTooltip(Tooltip.create(tr("help.add_book")));

        stackedPreview = height >= 270;
        int editorY = height - (stackedPreview ? 140 : 129);
        // The list grows into the free space above the editor, never into the editor or footer.
        rowsPerPage = 1 + (editorY - ROW_TOP - ROW_HEIGHT - 1) / ROW_STEP;
        int first = rulePage() * rowsPerPage;
        button("prev_page", left, 56, PAGE_BUTTON_WIDTH, () -> select(first - rowsPerPage)).active = first > 0;
        button("next_page", left + formWidth - PAGE_BUTTON_WIDTH, 56, PAGE_BUTTON_WIDTH, () -> select(first + rowsPerPage))
                .active = first + rowsPerPage < rules.size();
        for (int i = first; i < Math.min(first + rowsPerPage, rules.size()); i++) {
            RuleDraft rule = rules.get(i);
            int y = ROW_TOP + ROW_STEP * (i - first);
            int toggleWidth = 72;
            RuleRowButton row = addRenderableWidget(new RuleRowButton(i, y, formWidth - toggleWidth - GAP, rule));
            if (i == ruleIndex) selectedRow = row;
            addRenderableWidget(Button.builder(enabledLabel(rule), b -> {
                rule.enabled = !rule.enabled;
                b.setMessage(enabledLabel(rule));
                status = null;
                updatePreview();
            }).bounds(left + formWidth - toggleWidth, y, toggleWidth, ROW_HEIGHT).build());
        }

        if (!rules.isEmpty()) {
            RuleDraft rule = rules.get(ruleIndex);
            int half = (formWidth - GAP) / 2;
            button("match." + id(rule.match), left, editorY, half, () -> {
                rule.match = next(rule.match, Settings.Match.values());
                status = null;
                rebuildWidgets();
            });
            button("action." + id(rule.action), left + half + GAP, editorY, half, () -> {
                rule.action = next(rule.action, Settings.Action.values());
                status = null;
                rebuildWidgets();
            });
            field("pattern", editorY + 20, rule.pattern, Settings.MAX_RULE_TEXT, value -> rule.pattern = value)
                    .setEditable(rule.match != Settings.Match.L_SPAM);
            field("replacement", editorY + 40, rule.replacement, Settings.MAX_RULE_TEXT, value -> rule.replacement = value)
                    .setEditable(rule.action == Settings.Action.REPLACE);
        }
        field("sample", editorY + 60, sample, Settings.MAX_RULE_TEXT, value -> sample = value);
    }

    private int rulePage() { return ruleIndex / rowsPerPage; }
    private int pageCount() { return Math.max(1, (rules.size() + rowsPerPage - 1) / rowsPerPage); }

    private void initTags() {
        int cell = (formWidth - 3 * GAP) / 4;
        button("prev", left, 36, cell, () -> select(tagIndex - 1)).active = tagIndex > 0;
        button("next", left + cell + GAP, 36, cell, () -> select(tagIndex + 1)).active = tagIndex + 1 < tags.size();
        button("add", left + 2 * (cell + GAP), 36, cell, this::add).active = tags.size() < Settings.MAX_TAGS;
        button("delete", left + 3 * (cell + GAP), 36, cell, this::delete).active = !tags.isEmpty();
        int selfWidth = formWidth / 2;
        selfTagButton = button("detected_self", left + formWidth - selfWidth, 56, selfWidth, this::selectDetectedSelf);
        selfTagButton.setTooltip(Tooltip.create(tr("help.detected_self")));
        selfTagButton.active = ChatPresenter.detectedSelf() != null;
        if (!tags.isEmpty()) {
            TagDraft t = tags.get(tagIndex);
            field("account", 80, t.account, Settings.MAX_ACCOUNT, value -> t.account = value);
            prefixBox = legacyField("prefix", 102, t.prefix, Settings.MAX_AFFIX, value -> t.prefix = value);
            suffixBox = legacyField("suffix", 124, t.suffix, Settings.MAX_AFFIX, value -> t.suffix = value);
            nameColorBox = legacyField("name_color", 146, t.nameColor, Settings.MAX_NAME_COLOR, value -> t.nameColor = value);
        }
    }

    private void initServers() {
        int cell = (formWidth - 3 * GAP) / 4;
        button("prev", left, 36, cell, () -> select(serverIndex - 1)).active = serverIndex > 0;
        button("next", left + cell + GAP, 36, cell, () -> select(serverIndex + 1)).active = serverIndex + 1 < servers.size();
        button("add", left + 2 * (cell + GAP), 36, cell, this::add).active = servers.size() < Settings.MAX_SERVER_FORMATS;
        button("delete", left + 3 * (cell + GAP), 36, cell, this::delete).active = !servers.isEmpty();
        int currentWidth = formWidth / 2;
        Button current = button("current_server", left + formWidth - currentWidth, 55, currentWidth, this::useCurrentServer);
        current.setTooltip(Tooltip.create(tr("help.current_server")));
        current.active = ServerChatTags.currentAddress(minecraft) != null;
        if (servers.isEmpty()) return;
        ServerDraft f = servers.get(serverIndex);
        Button autoGg = button(autoGgOpen ? "auto_gg_back" : "auto_gg", left + SERVER_POSITION_WIDTH + GAP, 55,
                formWidth - currentWidth - SERVER_POSITION_WIDTH - 2 * GAP, () -> {
                    autoGgOpen = !autoGgOpen;
                    status = null;
                    rebuildWidgets();
                });
        autoGg.setTooltip(Tooltip.create(tr("help.auto_gg")));
        if (autoGgOpen) {
            initAutoGg(f);
            return;
        }
        field("server_address", 77, f.address, ServerChatFormat.MAX_ADDRESS, value -> f.address = value);
        field("self_display_name", 97, f.displayName, ServerChatFormat.MAX_ALIAS, value -> f.displayName = value);
    }

    private int autoGgChoicesY() { return Math.min(226, height - 68); }

    private void initAutoGg(ServerDraft draft) {
        addRenderableWidget(Button.builder(tr(draft.autoGgEnabled ? "button.auto_gg_on" : "button.auto_gg_off"), toggle -> {
            draft.autoGgEnabled = !draft.autoGgEnabled;
            toggle.setMessage(tr(draft.autoGgEnabled ? "button.auto_gg_on" : "button.auto_gg_off"));
            status = null;
        }).bounds(left + formWidth / 2, 77, formWidth - formWidth / 2, CONTROL_HEIGHT).build());
        field("auto_gg_delay", 99, draft.autoGgDelay, 16, value -> draft.autoGgDelay = value);
        int choicesY = autoGgChoicesY();
        var sample = new MultiLineEditBox(font, left, 121, formWidth, choicesY - 124,
                tr("auto_gg_paste"), tr("auto_gg_sample"));
        sample.setCharacterLimit(AUTO_GG_SAMPLE_LIMIT);
        sample.setValue(draft.autoGgSample);
        sample.setTooltip(Tooltip.create(tr("help.auto_gg_sample", AutoGgSettings.MAX_TRIGGER_LENGTH)));
        addRenderableWidget(sample);

        int half = (formWidth - GAP) / 2;
        Button prev = button("auto_gg_prev", left, choicesY, half, () -> chooseAutoGgLine(draft, -1));
        Button next = button("auto_gg_next", left + half + GAP, choicesY, half, () -> chooseAutoGgLine(draft, 1));
        Runnable refresh = () -> prev.active = next.active = draft.autoGgCandidates.size() > 1;
        sample.setValueListener(value -> {
            draft.updateAutoGgSample(value);
            refresh.run();
            status = null;
        });
        refresh.run();
    }

    private void chooseAutoGgLine(ServerDraft draft, int direction) {
        draft.chooseAutoGgLine(direction);
        status = null;
    }

    private void useCurrentServer() {
        String address = ServerChatTags.currentAddress(minecraft);
        if (address == null) return;
        for (int i = 0; i < servers.size(); i++) {
            var draft = servers.get(i);
            if (address.equals(ServerChatFormat.addressKey(draft.address))) {
                draft.enableCompatibility = true;
                select(i);
                return;
            }
        }
        if (!servers.isEmpty() && servers.get(serverIndex).address.isEmpty()) {
            var draft = servers.get(serverIndex);
            draft.address = address;
            draft.enableCompatibility = true;
            select(serverIndex);
        } else if (servers.size() < Settings.MAX_SERVER_FORMATS) {
            servers.add(new ServerDraft(address));
            select(servers.size() - 1);
        } else error("server_limit");
    }

    private void selectDetectedSelf() {
        var self = ChatPresenter.detectedSelf();
        if (self == null) return;
        String uuid = self.id().toString();
        int byAccount = -1;
        for (int i = 0; i < tags.size(); i++) {
            String account = tags.get(i).account;
            if (uuid.equalsIgnoreCase(account)) { select(i); return; }
            if (account.equalsIgnoreCase(self.account())) byAccount = i;
        }
        if (byAccount >= 0) select(byAccount);
        else if (!tags.isEmpty() && tags.get(tagIndex).account.isEmpty()) {
            tags.get(tagIndex).account = uuid;
            select(tagIndex);
        } else if (tags.size() < Settings.MAX_TAGS) {
            tags.add(new TagDraft(uuid, "", "", ""));
            select(tags.size() - 1);
        } else error("tag_limit");
    }

    // Inert compatibility for the exact-preserved independent diagnostics' return path.
    // No candidate widgets, polling, parsing, save gate or observation cache is created here.
    private void updateMatchWidgets() {}

    private void renderAutoGg(GuiGraphics g, ServerDraft draft) {
        Component address = draft.address.isEmpty() ? tr("field.server_address") : Component.literal(draft.address);
        drawLine(g, address, left, 82, formWidth / 2 - GAP, 0xe0e0e0);
        int selected = draft.autoGgCandidates.indexOf(draft.autoGgTrigger);
        Component selection = selected < 0 ? tr("auto_gg_unselected")
                : tr("auto_gg_selection", selected + 1, draft.autoGgCandidates.size(), draft.autoGgTrigger);
        drawLine(g, selection, left, autoGgChoicesY() + 22, formWidth, 0xe0e0e0);
    }

    private void renderInspection(GuiGraphics g) {
        var view = ChatPresenter.inspectionSnapshot();
        int y = 119, bottom = height - 40, step = Math.max(1, font.lineHeight);
        var lines = new ArrayList<String>();
        lines.add(tr("inspection.status", tr("inspection.state." + id(view.status()))).getString());
        lines.add(tr("inspection.source_label", tr("inspection.source." + id(view.source()))).getString());
        boolean located = view.nameLocated();
        lines.add(tr("inspection.rank_left", inspectionValue(view.rankLeft(), located, true)).getString());
        lines.add(tr("inspection.rank_right", inspectionValue(view.rankRight(), located, true)).getString());
        lines.add(tr("inspection.name", inspectionValue(view.name(), located, false)).getString());
        lines.add(tr("inspection.message", inspectionValue(view.message(), view.bodyLocated(), false)).getString());
        lines.add(tr("inspection.text_risk").getString());
        int rows = Math.max(0, (bottom - y) / step);
        boolean clipped = view.truncated() || lines.size() > rows;
        // Reserve one final line for an explicit truncation marker. Every field gets a row
        // at 300x240; extra height is used for finite codepoint-safe body wrapping.
        int payloadRows = Math.max(0, rows - 1);
        String bodyLine = lines.remove(5);
        var bodyLines = inspectionWrap(bodyLine, Math.min(16, Math.max(1, payloadRows - lines.size())));
        lines.addAll(5, bodyLines);
        if (!String.join("", bodyLines).equals(bodyLine)) clipped = true;
        for (int i = 0; i < lines.size() && i < payloadRows; i++) {
            String text = lines.get(i);
            int end = text.length();
            while (end > 0 && font.width(TextInput.literal(text.substring(0, end))) > formWidth - 2)
                end = text.offsetByCodePoints(end, -1);
            if (end != text.length()) clipped = true;
            g.drawString(font, TextInput.literal(text.substring(0, end)), left, y, 0xe0e0e0);
            y += step;
        }
        if (clipped && y + step <= bottom)
            g.drawString(font, TextInput.literal(tr("inspection.truncated").getString()), left, y, 0xffce70);
    }

    private List<String> inspectionWrap(String text, int limit) {
        var result = new ArrayList<String>();
        int start = 0;
        while (start < text.length() && result.size() < limit) {
            int end = start;
            while (end < text.length()) {
                int next = end + Character.charCount(text.codePointAt(end));
                if (font.width(TextInput.literal(text.substring(start, next))) > formWidth - 2) break;
                end = next;
            }
            if (end == start) break;
            result.add(text.substring(start, end));
            start = end;
        }
        return result;
    }

    private static String inspectionValue(String value, boolean located, boolean rank) {
        return !located ? tr("inspection.unparsed").getString()
                : value.isBlank() ? tr(rank ? "inspection.none" : "inspection.empty").getString() : value;
    }

    boolean isLegacyBox(EditBox box) {
        return box == prefixBox || box == suffixBox || box == nameColorBox;
    }

    @Override
    protected void setInitialFocus() {
        if (prefixBox != null) setFocused(prefixBox);
        else super.setInitialFocus();
    }

    @Override
    protected void repositionElements() {
        // Resizing may repaginate; keep the selected RuleDraft by index and the active editor's caret.
        FieldLabel focused = labels.stream().filter(label -> label.box() == getFocused()).findFirst().orElse(null);
        int cursor = focused == null ? 0 : focused.box().getCursorPosition();
        super.repositionElements();
        if (focused != null) {
            for (FieldLabel label : labels) {
                if (label.name().equals(focused.name())) {
                    setFocused(label.box());
                    label.box().setCursorPosition(cursor);
                    label.box().setHighlightPos(cursor);
                    break;
                }
            }
        }
    }

    @Override
    public void setFocused(GuiEventListener listener) {
        // A page/navigation button can rebuild the widgets before mouse dispatch tries to focus it.
        if (listener == null || children().contains(listener)) {
            if (listener != spaceActivatedColorBox) spaceActivatedColorBox = null;
            super.setFocused(listener);
        }
    }

    @Override
    public boolean keyPressed(int keyCode, int scanCode, int modifiers) {
        // GLFW sends SPACE's printable character independently of the consumed button key event.
        // Keep held-key repeats out of the editor too, but only for this color action's activation.
        if (keyCode == 32 && spaceActivatedColorBox != null && getFocused() == spaceActivatedColorBox) return true;
        spaceActivatedColorBox = null;
        GuiEventListener previous = getFocused();
        boolean handled = super.keyPressed(keyCode, scanCode, modifiers);
        if (handled && keyCode == 32 && previous instanceof InsertSectionButton insert && insert.colorCode
                && getFocused() == insert.box) spaceActivatedColorBox = insert.box;
        return handled;
    }

    @Override
    public boolean charTyped(char codePoint, int modifiers) {
        if (spaceActivatedColorBox != null) {
            if (codePoint == ' ' && getFocused() == spaceActivatedColorBox) return true;
            spaceActivatedColorBox = null;
        }
        return super.charTyped(codePoint, modifiers);
    }

    @Override
    public boolean keyReleased(int keyCode, int scanCode, int modifiers) {
        if (keyCode == 32) spaceActivatedColorBox = null;
        return super.keyReleased(keyCode, scanCode, modifiers);
    }

    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        spaceActivatedColorBox = null;
        if (!super.mouseClicked(mouseX, mouseY, button)) return false;
        // ContainerEventHandler focuses the clicked button after onPress; leave its editor focused instead.
        if (getFocused() instanceof InsertSectionButton insert) setFocused(insert.box);
        return true;
    }

    private void page(Page next) {
        autoGgOpen = false;
        page = next;
        status = null;
        rebuildWidgets();
    }

    private void select(int i) {
        switch (page) {
            case RULES -> ruleIndex = i;
            case TAGS -> tagIndex = i;
            case SERVERS -> serverIndex = i;
        }
        status = null;
        rebuildWidgets();
    }

    private void add() {
        if (page == Page.SERVERS) {
            servers.add(new ServerDraft(""));
            select(servers.size() - 1);
        } else if (page == Page.TAGS) {
            tags.add(new TagDraft("", "", "", ""));
            select(tags.size() - 1);
        } else {
            rules.add(new RuleDraft(new Settings.Rule(false, Settings.Match.PART, "word", Settings.Action.REPLACE, "")));
            select(rules.size() - 1);
        }
    }

    private void delete() {
        if (page == Page.SERVERS) {
            servers.remove(serverIndex);
            if (servers.isEmpty()) autoGgOpen = false;
            select(Math.min(serverIndex, Math.max(0, servers.size() - 1)));
        } else if (page == Page.TAGS) {
            tags.remove(tagIndex);
            select(Math.min(tagIndex, Math.max(0, tags.size() - 1)));
        } else {
            rules.remove(ruleIndex);
            select(Math.min(ruleIndex, Math.max(0, rules.size() - 1)));
        }
    }

    private void move(int delta) {
        Collections.swap(rules, ruleIndex, ruleIndex + delta);
        select(ruleIndex + delta);
    }

    private void chooseBook() {
        String file;
        try (MemoryStack stack = MemoryStack.stackPush()) {
            var patterns = stack.pointers(stack.UTF8("*.md"), stack.UTF8("*.json"));
            file = TinyFileDialogs.tinyfd_openFileDialog(tr("button.add_book").getString(), "", patterns,
                    tr("book_filter").getString(), false);
        } catch (LinkageError | RuntimeException e) {
            error("book_picker_error");
            return;
        }
        if (importBook(file)) rebuildWidgets();
    }

    private boolean importBook(String file) {
        if (file == null) return false; // Cancelled: preserve the draft, selection and status.
        List<Settings.Rule> incoming;
        try {
            incoming = FilterBook.read(Path.of(file));
        } catch (IOException | IllegalArgumentException | IllegalStateException | SecurityException e) {
            // Do not log or display exceptions that might include the selected path.
            error("book_read_error");
            return false;
        }
        List<Settings.Rule> current;
        try {
            current = ruleValues();
        } catch (IllegalArgumentException e) {
            error("book_draft_error");
            return false;
        }
        List<Settings.Rule> merged;
        try {
            merged = FilterBook.merge(current, incoming);
        } catch (IllegalArgumentException e) {
            error("book_limit", Settings.MAX_RULES);
            return false;
        }
        int additional = merged.size() - current.size();
        if (additional > 0) {
            // Append only after validation, retaining existing RuleDraft instances and unsaved edits.
            rules.addAll(merged.subList(current.size(), merged.size()).stream().map(RuleDraft::new).toList());
            ruleIndex = current.size();
        }
        statusError = false;
        status = tr("book_added", additional);
        return additional > 0;
    }

    private void error(String key, Object... args) {
        statusError = true;
        status = tr(key, args);
    }

    private EditBox legacyField(String name, int y, String value, int maxLength, Consumer<String> update) {
        boolean colorCode = name.equals("name_color");
        Component caption = colorCode ? tr("button.edit_name_color") : tr("button.insert_section", String.valueOf(TextInput.FORMAT_MARKER));
        int buttonWidth = Math.min(formWidth / 3, font.width(TextInput.literal(caption.getString())) + 12);
        EditBox box = field(name, y, value, maxLength, update, buttonWidth + GAP);
        literalTooltip(box, tr("help." + name));
        addRenderableWidget(new InsertSectionButton(left + formWidth - buttonWidth, y, buttonWidth, caption, box, colorCode));
        return box;
    }

    private EditBox field(String name, int y, String value, int maxLength, Consumer<String> update) {
        return field(name, y, value, maxLength, update, 0);
    }

    private EditBox field(String name, int y, String value, int maxLength, Consumer<String> update, int reservedWidth) {
        Component label = tr("field." + name);
        int labelWidth = Math.min(110, formWidth / 3);
        EditBox box = new EditBox(font, left + labelWidth, y, formWidth - labelWidth - reservedWidth, CONTROL_HEIGHT, label);
        labels.add(new FieldLabel(name, label, y + 5, labelWidth - 6, box));
        box.setMaxLength(maxLength);
        box.setValue(value);
        box.setTooltip(Tooltip.create(tr("help." + name)));
        box.setResponder(text -> {
            update.accept(text);
            if (selectedRow != null) selectedRow.refresh();
            status = null;
            updatePreview();
        });
        return addRenderableWidget(box);
    }

    private Button button(String name, int x, int y, int w, Runnable action) {
        return addRenderableWidget(Button.builder(tr("button." + name), b -> action.run()).bounds(x, y, w, CONTROL_HEIGHT).build());
    }

    private static Component enabledLabel(RuleDraft rule) { return tr(rule.enabled ? "button.enabled" : "button.disabled"); }

    private void updatePreview() {
        if (page == Page.SERVERS) {
            before = after = null;
        } else if (page == Page.TAGS) {
            if (tags.isEmpty()) { before = after = null; return; }
            TagDraft t = tags.get(tagIndex);
            String account = Settings.isAccountName(t.account) ? t.account : "qaz";
            before = Component.literal(account);
            after = LegacyText.decorateName(LegacyText.colorPlayerName(before, account, t.nameColor, Style.EMPTY),
                    t.prefix, t.suffix);
        } else {
            before = Component.literal(sample);
            try {
                var result = RuleEngine.apply(ruleValues(), sample, List.of());
                String output = result.preview(sample);
                after = result.hidden() ? tr("hidden") : output.isEmpty() ? tr("empty_output") : Component.literal(output);
            } catch (IllegalArgumentException e) {
                after = tr("invalid_rule");
            }
        }
    }

    private List<Settings.Rule> ruleValues() { return rules.stream().map(RuleDraft::value).toList(); }

    private void save() {
        var formats = new ArrayList<ServerChatFormat>();
        var addresses = new HashSet<String>();
        for (int i = 0; i < servers.size(); i++) {
            ServerDraft draft = servers.get(i);
            if (!ServerChatFormat.validSelfDisplayName(draft.displayName)) {
                showServerError(i, "invalid_self_display_name");
                return;
            }
            int delay = draft.autoGgDelaySeconds();
            if (delay < 0) {
                showServerError(i, "invalid_auto_gg_delay");
                return;
            }
            if (draft.autoGgEnabled && draft.autoGgTrigger.isEmpty()) {
                showServerError(i, "invalid_auto_gg_trigger");
                return;
            }
            ServerChatFormat format;
            try {
                format = draft.value(new AutoGgSettings(draft.autoGgEnabled, draft.autoGgTrigger, delay));
            } catch (IllegalArgumentException e) {
                showServerError(i, "invalid_server");
                return;
            }
            if (!addresses.add(format.address())) {
                showServerError(i, "duplicate_server");
                return;
            }
            formats.add(format);
        }
        for (int i = 0; i < tags.size(); i++) {
            if (!Settings.isValidNameColor(tags.get(i).nameColor)) {
                page = Page.TAGS;
                select(i);
                setFocused(nameColorBox);
                error("invalid_name_color");
                return;
            }
        }
        Settings next;
        try {
            next = new Settings(ruleValues(), tags.stream().map(TagDraft::value).toList(), formats);
        } catch (IllegalArgumentException e) {
            error("invalid");
            return;
        }
        try {
            store.save(next);
            onClose();
        } catch (IOException | SecurityException e) {
            ClientFeatures.LOG.warn("Could not save chat filter settings", e);
            error("save_error");
        }
    }

    private void showServerError(int i, String key) {
        page = Page.SERVERS;
        autoGgOpen = key.startsWith("invalid_auto_gg_");
        select(i);
        error(key);
    }

    @Override
    public void onClose() { minecraft.setScreen(parent); }

    @Override
    public void render(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        renderBackground(g, mouseX, mouseY, partialTick);
        super.render(g, mouseX, mouseY, partialTick);
        if (!fitsEditor()) {
            if (height >= 48 && formWidth > 0) {
                center(g, tr("screen_small", MIN_WIDTH, MIN_HEIGHT), width / 2, height / 2 - 10, formWidth, 0xffffff);
            }
            return;
        }
        boolean loadFailed = store.loadError() != null;
        Component heading = loadFailed && status != null ? tr("load_error") : title;
        int headingWidth = diagnosticButton == null ? formWidth : Math.max(0, formWidth - diagnosticButton.getWidth() - GAP);
        center(g, heading, left + headingWidth / 2, 4, headingWidth, heading == title ? 0xffffff : 0xff8080);
        if (page == Page.SERVERS) {
            Component step = servers.isEmpty() ? tr("empty_list") : tr("position", serverIndex + 1, servers.size());
            drawLine(g, step, left + 2, 60, servers.isEmpty() ? formWidth / 2 - GAP : SERVER_POSITION_WIDTH - 2, 0xa0a0a0);
            if (autoGgOpen && !servers.isEmpty()) renderAutoGg(g, servers.get(serverIndex));
            else renderInspection(g);
        } else if (page == Page.TAGS) {
            Component step = tags.isEmpty() ? tr("empty_list") : tr("position", tagIndex + 1, tags.size());
            drawLine(g, step, left + 2, 61, formWidth / 2 - GAP, 0xa0a0a0);
            selfTagButton.active = ChatPresenter.detectedSelf() != null;
        } else {
            center(g, tr("rule_page", rulePage() + 1, pageCount()), width / 2, 61,
                    formWidth - 2 * (PAGE_BUTTON_WIDTH + GAP), 0xe0e0e0);
            if (rules.isEmpty()) center(g, tr("empty_list"), width / 2, ROW_TOP + 4, formWidth, 0xa0a0a0);
        }
        for (FieldLabel label : labels) drawLine(g, label.text(), left, label.y(), label.width(), 0xe0e0e0);
        if (before != null) {
            if (page == Page.TAGS || stackedPreview) {
                drawLine(g, tr("before", before), left, height - 59, formWidth, 0xe0e0e0);
                drawLine(g, tr("after", after), left, height - 48, formWidth, 0xe0e0e0);
            } else {
                int half = (formWidth - GAP) / 2;
                drawLine(g, tr("before", before), left, height - 48, half, 0xe0e0e0);
                drawLine(g, tr("after", after), left + half + GAP, height - 48, half, 0xe0e0e0);
            }
        }
        boolean badNameColor = nameColorBox != null && !Settings.isValidNameColor(tags.get(tagIndex).nameColor);
        boolean editableOverflow = page == Page.TAGS && !tags.isEmpty() && tags.get(tagIndex).editableOverflow();
        Component note = status != null ? status : loadFailed ? tr("load_error") : badNameColor ? tr("invalid_name_color")
                : editableOverflow ? tr("format_edit_overflow", Settings.MAX_AFFIX) : page == Page.RULES ? tr("order_hint") : null;
        int color = status != null ? (statusError ? 0xff8080 : 0x90e890) : loadFailed || badNameColor ? 0xff8080 : 0xa0a0a0;
        if (note != null) center(g, note, width / 2, height - 36, formWidth, color);
        // All widgets (including their normal WidgetTooltipHolder scheduling) have rendered already.
        // Override only these settings hints with raw sequences; previews/chat semantics remain unchanged.
        renderLiteralHint();
    }

    private void literalTooltip(AbstractWidget widget, Component text) {
        widget.setTooltip(Tooltip.create(text)); // Keep vanilla narration; Tooltip's constructor is private.
        literalHints.add(new LiteralHint(widget, text));
    }

    private void renderLiteralHint() {
        LiteralHint chosen = null;
        for (LiteralHint hint : literalHints) {
            if (hint.widget().visible && hint.widget().isHovered()) { chosen = hint; break; }
        }
        boolean hoveredOther = children().stream().anyMatch(child -> child instanceof AbstractWidget widget
                && widget.visible && widget.isHovered());
        if (chosen == null && !hoveredOther && minecraft.getLastInputType().isKeyboard()) {
            for (LiteralHint hint : literalHints) {
                if (hint.widget().visible && hint.widget().isFocused()) { chosen = hint; break; }
            }
        }
        if (chosen != null) {
            var widget = chosen.widget();
            ClientTooltipPositioner positioner = !widget.isHovered() && widget.isFocused() && minecraft.getLastInputType().isKeyboard()
                    ? new BelowOrAboveWidgetTooltipPositioner(widget.getRectangle()) : new MenuTooltipPositioner(widget.getRectangle());
            setTooltipForNextRenderPass(literalHintLines(chosen.text().getString(), Math.min(170, width - 16), font::width), positioner, true);
        }
    }

    /** Literal wrapping with raw Font metrics, never Font.split(Component) which interprets section codes. */
    static List<FormattedCharSequence> literalHintLines(String text, int width, ToIntFunction<FormattedCharSequence> measure) {
        var lines = new ArrayList<FormattedCharSequence>();
        int start = 0;
        while (start < text.length()) {
            int end = start, space = -1;
            while (end < text.length() && text.charAt(end) != '\n') {
                int next = end + Character.charCount(text.codePointAt(end));
                if (end > start && measure.applyAsInt(TextInput.literal(text.substring(start, next))) > width) break;
                if (Character.isWhitespace(text.codePointAt(end))) space = end;
                end = next;
            }
            if (end < text.length() && text.charAt(end) != '\n' && space > start) end = space;
            lines.add(TextInput.literal(text.substring(start, end)));
            start = end;
            if (start < text.length() && Character.isWhitespace(text.codePointAt(start))) start += Character.charCount(text.codePointAt(start));
        }
        return List.copyOf(lines);
    }

    /** In narrow/translated buttons, retain the preferred formatting marker in the caption. */
    static String literalButtonCaption(String text, int width, ToIntFunction<FormattedCharSequence> measure) {
        if (measure.applyAsInt(TextInput.literal(text)) <= width) return text;
        String tail = "… " + TextInput.FORMAT_MARKER;
        int end = text.indexOf(TextInput.FORMAT_MARKER);
        if (end < 0) end = text.length();
        while (end > 0 && measure.applyAsInt(TextInput.literal(text.substring(0, end) + tail)) > width) {
            end = text.offsetByCodePoints(end, -1);
        }
        return measure.applyAsInt(TextInput.literal(tail)) > width ? String.valueOf(TextInput.FORMAT_MARKER) : text.substring(0, end) + tail;
    }

    /** Called only for the dedicated editable two-character name-color field, after screen focus is restored. */
    static void prepareNameColor(EditBox box) {
        if (!box.canConsumeInput()) return;
        String value = box.getValue();
        if (!value.isEmpty() && FormatCodes.isValidNameColor(value)) {
            // Includes legacy section-sign colors: keep the code, rewrite only this validated token.
            box.setValue(FormatCodes.toEditable(value));
            value = box.getValue();
        } else if (!value.startsWith(String.valueOf(TextInput.FORMAT_MARKER)) || value.equals("&&")) {
            box.setValue(String.valueOf(TextInput.FORMAT_MARKER));
            value = box.getValue();
        }
        box.setCursorPosition(1);
        box.setHighlightPos(value.length()); // Existing second character is selected for replacement.
    }

    /** Navigation alone waits for SPACE release. Its printable GLFW event stays on the old
     * button-only focus, never the parent's auto-focused editor. Existing editor input is untouched. */
    private static final class NavigationButton extends Button {
        private boolean space;
        NavigationButton(int x, int y, int width, int height, Component label, Runnable action) {
            super(x, y, width, height, label, button -> action.run(), DEFAULT_NARRATION);
        }
        @Override
        public boolean keyPressed(int key, int scan, int modifiers) {
            if (key == 32 && active && visible) { space = true; return true; }
            return super.keyPressed(key, scan, modifiers);
        }
        @Override
        public void setFocused(boolean focused) {
            if (!focused) space = false;
            super.setFocused(focused);
        }
        @Override
        public boolean keyReleased(int key, int scan, int modifiers) {
            if (key == 32 && space) {
                space = false;
                if (isFocused() && active && visible) onPress();
                return true;
            }
            return super.keyReleased(key, scan, modifiers);
        }
    }

    /** Read-only view. No draft conversion, save, reset control, identity or message history. */
    private static final class DiagnosticScreen extends Screen {
        private final SettingsScreen parent;
        private final int previousCandidateIndex;
        private ChatPresenter.DiagnosticSnapshot snapshot;
        private int offset;
        private Button previous, next;
        DiagnosticScreen(SettingsScreen parent) {
            super(tr("diagnostics.title"));
            this.parent = parent;
            previousCandidateIndex = parent.candidateIndex;
        }
        @Override
        protected void init() {
            snapshot = ChatPresenter.Diagnostics.snapshot();
            int w = Math.max(0, Math.min(600, width - 12));
            int left = (width - w) / 2;
            int gap = Math.min(4, w / 3);
            int cell = Math.max(0, (w - 2 * gap) / 3);
            int y = Math.max(0, height - 22);
            previous = addRenderableWidget(Button.builder(tr("button.prev_page"), b -> turn(-1))
                    .bounds(left, y, cell, 18).build());
            next = addRenderableWidget(Button.builder(tr("button.next_page"), b -> turn(1))
                    .bounds(left + cell + gap, y, cell, 18).build());
            addRenderableWidget(new NavigationButton(left + 2 * (cell + gap), y,
                    Math.max(0, w - 2 * (cell + gap)), 18, tr("button.diagnostics_back"), this::onClose));
            updateButtons();
        }
        private int rows() { return Math.max(0, (height - 44) / Math.max(1, font.lineHeight)); }
        private List<FormattedCharSequence> lines() {
            int w = Math.max(1, Math.min(600, width - 12));
            var result = new ArrayList<FormattedCharSequence>();
            result.addAll(font.split(tr(snapshot.connected() ? "diagnostics.connected" : "diagnostics.disconnected"), w));
            result.addAll(font.split(tr("diagnostics.live_rules", snapshot.enabledRules()), w));
            result.addAll(font.split(tr("diagnostics.coverage"), w));
            result.addAll(font.split(tr("diagnostics.privacy"), w));
            for (var route : ChatPresenter.Route.values()) {
                result.addAll(font.split(tr("diagnostics.route." + id(route)), w));
                result.addAll(font.split(tr("diagnostics.entries", snapshot.entries(route)), w));
                result.addAll(font.split(tr("diagnostics.last", tr("diagnostics.reason." + id(snapshot.last(route)))), w));
                for (var reason : ChatPresenter.Reason.values()) {
                    if (reason == ChatPresenter.Reason.NOT_OBSERVED) continue;
                    // Put every full decimal counter on its own wrapped line; never truncate 19 digits.
                    result.addAll(font.split(tr("diagnostics.reason." + id(reason)), w));
                    result.addAll(font.split(Component.literal(Long.toString(snapshot.count(route, reason))), w));
                }
            }
            return result;
        }
        private void turn(int direction) {
            offset = Math.max(0, offset + direction * Math.max(1, rows()));
            updateButtons();
        }
        private void updateButtons() {
            int size = lines().size(), step = Math.max(1, rows());
            offset = Math.min(offset, Math.max(0, ((size - 1) / step) * step));
            previous.active = offset > 0 && rows() > 0;
            next.active = offset + step < size && rows() > 0;
        }
        @Override
        public void tick() {
            super.tick();
            snapshot = ChatPresenter.Diagnostics.snapshot();
            updateButtons();
        }
        @Override
        public void onClose() {
            minecraft.setScreen(parent); // SAME instance, draft models and selected indices survive.
            parent.candidateIndex = Math.min(previousCandidateIndex, Math.max(0, parent.candidates.size() - 1));
            if (parent.candidateButton != null) parent.updateMatchWidgets();
            // Rebuilt widgets may auto-focus a text field. Navigation must not type into it.
            parent.setFocused(parent.diagnosticButton);
        }
        @Override
        public void render(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
            super.render(g, mouseX, mouseY, partialTick);
            int w = Math.max(1, Math.min(600, width - 12)), left = (width - w) / 2;
            if (height >= 44) {
                g.drawCenteredString(font, Language.getInstance().getVisualOrder(font.substrByWidth(title, w)), width / 2, 4, 0xffffff);
                var lines = lines();
                for (int i = 0; i < rows() && offset + i < lines.size(); i++)
                    g.drawString(font, lines.get(offset + i), left, 20 + i * font.lineHeight, 0xe0e0e0);
            }
        }
    }

    private record LiteralHint(AbstractWidget widget, Component text) {}

    private void drawLine(GuiGraphics g, Component text, int x, int y, int w, int color) {
        g.drawString(font, Language.getInstance().getVisualOrder(font.substrByWidth(text, w - 1)), x, y, color);
    }

    private void center(GuiGraphics g, Component text, int x, int y, int w, int color) {
        g.drawCenteredString(font, Language.getInstance().getVisualOrder(font.substrByWidth(text, w - 2)), x, y, color);
    }

    private static Component tr(String key, Object... args) { return Component.translatable(KEY + key, args); }
    private static String id(Enum<?> value) { return value.name().toLowerCase(Locale.ROOT); }
    private static <T extends Enum<T>> T next(T current, T[] values) { return values[(current.ordinal() + 1) % values.length]; }
    private record FieldLabel(String name, Component text, int y, int width, EditBox box) {}

    private final class RuleRowButton extends Button {
        private final int rowIndex;
        private final RuleDraft rule;

        RuleRowButton(int index, int y, int width, RuleDraft rule) {
            super(left, y, width, ROW_HEIGHT, Component.empty(), b -> {
                if (ruleIndex != index) select(index);
            }, DEFAULT_NARRATION);
            this.rowIndex = index;
            this.rule = rule;
            refresh();
        }

        void refresh() {
            Component text = rule.match == Settings.Match.L_SPAM ? tr("button.match.l_spam") : Component.literal(rule.pattern);
            setMessage(tr(rowIndex == ruleIndex ? "selected_rule_row" : "rule_row", rowIndex + 1, text));
        }

        @Override
        public void renderString(GuiGraphics g, Font font, int color) {
            String text = getMessage().getString();
            int available = getWidth() - 9;
            if (font.width(text) > available) text = font.plainSubstrByWidth(text, available - font.width("…")) + "…";
            g.drawString(font, text, getX() + 4, getY() + (getHeight() - font.lineHeight) / 2 + 1,
                    rowIndex == ruleIndex ? 0xffc0e8ff : color);
        }
    }

    private final class InsertSectionButton extends Button {
        private final EditBox box;
        private final boolean colorCode;

        InsertSectionButton(int x, int y, int width, Component caption, EditBox box, boolean colorCode) {
            super(x, y, width, CONTROL_HEIGHT, caption, button -> {
                SettingsScreen.this.setFocused(box);
                if (colorCode) prepareNameColor(box);
                else box.charTyped(TextInput.FORMAT_MARKER, 0);
            }, DEFAULT_NARRATION);
            this.box = box;
            this.colorCode = colorCode;
            literalTooltip(this, tr(colorCode ? "help.edit_name_color" : "help.insert_section"));
        }

        @Override
        public void renderString(GuiGraphics graphics, Font font, int color) {
            // Retain the existing literal renderer; only clipping/measurement changes here, not the global font.
            String caption = literalButtonCaption(getMessage().getString(), getWidth() - 4, font::width);
            graphics.drawCenteredString(font, TextInput.literal(caption), getX() + getWidth() / 2,
                    getY() + (getHeight() - font.lineHeight) / 2 + 1, color);
        }
    }

    private static final class RuleDraft {
        boolean enabled;
        Settings.Match match;
        String pattern;
        Settings.Action action;
        String replacement;

        RuleDraft(Settings.Rule rule) {
            enabled = rule.enabled();
            match = rule.match();
            pattern = rule.pattern();
            action = rule.action();
            replacement = rule.replacement();
        }

        Settings.Rule value() { return new Settings.Rule(enabled, match, pattern, action, replacement); }
    }

    private enum Page { RULES, TAGS, SERVERS }

    private static final class ServerDraft {
        String address;
        final ServerChatFormat original;
        String displayName;
        boolean enableCompatibility;
        boolean autoGgEnabled;
        String autoGgDelay = Integer.toString(AutoGgSettings.DEFAULTS.delaySeconds());
        String autoGgSample = "";
        String autoGgTrigger = "";
        List<String> autoGgCandidates = List.of();

        ServerDraft(String address) {
            original = null;
            this.address = address;
            displayName = "";
        }

        ServerDraft(ServerChatFormat f) {
            original = f;
            address = f.address();
            displayName = f.selfDisplayName() == null ? "" : f.selfDisplayName();
            autoGgEnabled = f.autoGg().enabled();
            autoGgDelay = Integer.toString(f.autoGg().delaySeconds());
            updateAutoGgSample(f.autoGg().triggerLine());
        }

        void updateAutoGgSample(String sample) {
            autoGgSample = sample;
            // A paste at the widget cap can end mid-line: keep only definitely complete earlier lines.
            String complete = sample.length() < AUTO_GG_SAMPLE_LIMIT ? sample : sample.substring(0, sample.lastIndexOf('\n') + 1);
            autoGgCandidates = complete.lines().filter(AutoGgSettings::validTriggerLine).map(String::strip).distinct().toList();
            if (!autoGgCandidates.contains(autoGgTrigger))
                autoGgTrigger = autoGgCandidates.size() == 1 ? autoGgCandidates.getFirst() : "";
        }

        void chooseAutoGgLine(int direction) {
            if (autoGgCandidates.isEmpty()) return;
            int index = autoGgCandidates.indexOf(autoGgTrigger);
            int next = index < 0 && direction < 0 ? -1 : index + direction;
            autoGgTrigger = autoGgCandidates.get(Math.floorMod(next, autoGgCandidates.size()));
        }

        int autoGgDelaySeconds() {
            String text = autoGgDelay.strip();
            if (!text.matches("[0-9]{1,2}")) return -1;
            int delay = Integer.parseInt(text);
            return delay <= AutoGgSettings.MAX_DELAY ? delay : -1;
        }

        ServerChatFormat value(AutoGgSettings autoGg) {
            if (original == null)
                return new ServerChatFormat(address, "{name}: {message}", "", "", "", null, false, true, "", displayName, autoGg);
            boolean unchanged = !enableCompatibility && address.equals(original.address())
                    && displayName.equals(original.selfDisplayName() == null ? "" : original.selfDisplayName());
            if (unchanged && autoGg.equals(original.autoGg())) return original;
            return new ServerChatFormat(address, original.template(), original.alias(), original.searchName(), original.matchedName(),
                    original.matchOwner(), original.looseSelfAuthor(), original.autoLayout(), original.autoLoginName(),
                    unchanged ? original.selfDisplayName() : displayName, autoGg);
        }
    }

    /** Do not let EditBox.setValue truncate an expanded escape representation on open. */
    static String editableValue(String value, int limit) {
        String editable = FormatCodes.toEditable(value);
        return editable.length() <= limit ? editable : value;
    }

    private static final class TagDraft {
        String account, prefix, suffix, nameColor;
        TagDraft(String account, String prefix, String suffix, String nameColor) {
            this.account = account;
            this.prefix = editableValue(prefix, Settings.MAX_AFFIX);
            this.suffix = editableValue(suffix, Settings.MAX_AFFIX);
            this.nameColor = editableValue(nameColor, Settings.MAX_NAME_COLOR);
        }
        boolean editableOverflow() {
            return FormatCodes.toEditable(prefix).length() > Settings.MAX_AFFIX
                    || FormatCodes.toEditable(suffix).length() > Settings.MAX_AFFIX
                    || FormatCodes.toEditable(nameColor).length() > Settings.MAX_NAME_COLOR;
        }
        Settings.Tag value() { return new Settings.Tag(account, prefix, suffix, nameColor); }
    }
}
