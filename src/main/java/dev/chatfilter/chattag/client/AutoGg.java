package dev.chatfilter.chattag.client;

import dev.chatfilter.chattag.core.ServerChatFormat.AutoGgSettings;
import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.contents.TranslatableContents;

import java.util.concurrent.TimeUnit;

/** Receives new server notices and sends normal chat from the client thread. */
public final class AutoGg {
    private static final int MAX_NOTICE = 8192;
    private static final State STATE = new State();

    private AutoGg() {}

    public static void observe(ClientPacketListener source, Component notice) {
        Minecraft minecraft = Minecraft.getInstance();
        if (source != minecraft.getConnection()) return;
        try {
            Context current = context(minecraft);
            if (current != null && isTrigger(notice, current.rule().triggerLine())) {
                STATE.arm(current, System.nanoTime());
            }
        } catch (RuntimeException failure) {
            // An Auto GG observation must not interrupt ordinary chat display.
            ClientFeatures.LOG.debug("Could not read Auto GG notice", failure);
        }
    }

    static void tick(Minecraft minecraft) {
        if (STATE.idle()) return;
        Context current = context(minecraft);
        if (STATE.consume(current, System.nanoTime())) {
            try {
                current.connection().sendChat("gg");
            } catch (RuntimeException failure) {
                ClientFeatures.LOG.warn("Could not send Auto GG", failure);
            }
        }
    }

    private static Context context(Minecraft minecraft) {
        ClientPacketListener connection = minecraft.getConnection();
        if (connection == null || minecraft.player == null || minecraft.level == null) return null;
        String address = ServerChatTags.currentAddress(minecraft);
        if (address == null) return null;
        var format = ClientFeatures.settings().serverFormatFor(address);
        if (format == null || !format.autoGg().enabled()) return null;
        return new Context(connection, address, format.autoGg());
    }

    static boolean isTrigger(Component notice, String expected) {
        if (expected.isEmpty()) return false;
        if (notice.getContents() instanceof TranslatableContents translated) {
            String key = translated.getKey();
            if (key.startsWith("chat.type.") || key.startsWith("commands.message.display.")) return false;
        }
        String visible = notice.getString(MAX_NOTICE + 1);
        if (visible.length() > MAX_NOTICE) return false;
        String plain = ChatFormatting.stripFormatting(visible);
        return plain.lines().anyMatch(line -> line.strip().equals(expected));
    }

    record Context(ClientPacketListener connection, String address, AutoGgSettings rule) {}

    static final class State {
        private static final long DEBOUNCE = TimeUnit.SECONDS.toNanos(5);
        private Context owner;
        private boolean pending;
        private long deadline;

        boolean idle() {
            return owner == null;
        }

        void arm(Context current, long now) {
            if (current.equals(owner) && (pending || now - deadline < 0)) return;
            owner = current;
            pending = true;
            deadline = now + TimeUnit.SECONDS.toNanos(current.rule().delaySeconds());
        }

        boolean consume(Context current, long now) {
            if (owner == null) return false;
            if (!owner.equals(current)) {
                owner = null;
                pending = false;
                return false;
            }
            if (now - deadline < 0) return false;
            if (!pending) {
                owner = null;
                return false;
            }
            pending = false;
            deadline = now + DEBOUNCE;
            return true;
        }
    }
}
