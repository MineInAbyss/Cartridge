package com.mineinabyss.cartridge.tracker;

import it.unimi.dsi.fastutil.objects.Reference2ObjectMap;
import it.unimi.dsi.fastutil.objects.Reference2ObjectOpenHashMap;
import java.util.ArrayList;
import java.util.function.Consumer;
import net.minecraft.network.protocol.Packet;
import net.minecraft.server.network.ServerGamePacketListenerImpl;
import net.minecraft.server.network.ServerPlayerConnection;
import org.jspecify.annotations.NullMarked;

/**
 * The packets one thread of a tracker pass has for each viewer, handed to the network thread as one task per viewer instead of one per packet.
 * Only used by the thread that owns it
 */
@NullMarked
public final class SendBatch {
    private final Reference2ObjectOpenHashMap<ServerGamePacketListenerImpl, ArrayList<Packet<?>>> packets = new Reference2ObjectOpenHashMap<>();

    /**
     * Returns false for connections that replace the send method, the caller sends the packet itself then
     */
    public boolean add(final ServerPlayerConnection connection, final Packet<?> packet) {
        if (connection.getClass() != ServerGamePacketListenerImpl.class) {
            return false;
        }
        final ServerGamePacketListenerImpl listener = (ServerGamePacketListenerImpl) connection;
        ArrayList<Packet<?>> list = this.packets.get(listener);
        if (list == null) {
            this.packets.put(listener, list = new ArrayList<>());
        }
        list.add(packet);
        return true;
    }

    void flush(final Consumer<Throwable> onFailure) {
        for (final Reference2ObjectMap.Entry<ServerGamePacketListenerImpl, ArrayList<Packet<?>>> entry : this.packets.reference2ObjectEntrySet()) {
            try {
                entry.getKey().cartridge$sendAll(entry.getValue());
            } catch (final Throwable t) {
                onFailure.accept(t);
            }
        }
        this.packets.clear();
    }
}
