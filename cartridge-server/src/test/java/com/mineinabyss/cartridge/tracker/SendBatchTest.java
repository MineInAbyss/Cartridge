package com.mineinabyss.cartridge.tracker;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;

import io.netty.channel.embedded.EmbeddedChannel;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.network.Connection;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.PacketFlow;
import net.minecraft.network.protocol.game.ClientboundSetHealthPacket;
import net.minecraft.server.network.ServerGamePacketListenerImpl;
import net.minecraft.server.network.ServerPlayerConnection;
import org.bukkit.support.environment.Normal;
import org.junit.jupiter.api.Test;

@Normal
class SendBatchTest {

    private static Packet<?> packet(final int number) {
        return new ClientboundSetHealthPacket(number, number, 0);
    }

    @Test
    void packetsLeaveInOrderAsOneTask() {
        final EmbeddedChannel channel = new EmbeddedChannel();
        final Connection connection = new Connection(PacketFlow.SERVERBOUND);
        connection.channel = channel;

        final List<Packet<?>> packets = List.of(packet(1), packet(2), packet(3));
        assertTrue(connection.cartridge$sendAll(packets, false));
        channel.runPendingTasks();
        assertTrue(channel.outboundMessages().isEmpty());

        assertTrue(connection.cartridge$sendAll(List.of(packet(4)), true));
        channel.runPendingTasks();
        final List<Object> written = new ArrayList<>(channel.outboundMessages());
        assertEquals(4, written.size());
        assertEquals(packets, written.subList(0, 3));
    }

    @Test
    void packetsThatNeedTheQueueAreLeftToTheCaller() {
        final EmbeddedChannel channel = new EmbeddedChannel();
        final Connection connection = new Connection(PacketFlow.SERVERBOUND);
        assertFalse(connection.cartridge$sendAll(List.of(packet(1)), true));
        connection.channel = channel;

        final Packet<?> notReady = new ClientboundSetHealthPacket(1, 1, 0) {
            @Override
            public boolean isReady() {
                return false;
            }
        };
        assertFalse(connection.cartridge$sendAll(List.of(packet(1), notReady), true));

        final Packet<?> withExtra = new ClientboundSetHealthPacket(1, 1, 0) {
            @Override
            public List<Packet<?>> getExtraPackets() {
                return List.of(packet(2));
            }
        };
        assertFalse(connection.cartridge$sendAll(List.of(packet(1), withExtra), true));
        channel.runPendingTasks();
        assertTrue(channel.outboundMessages().isEmpty());

        final Connection replaced = new Connection(PacketFlow.SERVERBOUND) {
        };
        replaced.channel = channel;
        assertFalse(replaced.cartridge$sendAll(List.of(packet(1)), true));
    }

    @Test
    void eachViewerGetsItsOwnPacketsAndOneFailureDoesNotStopTheOthers() {
        final ServerGamePacketListenerImpl first = mock(ServerGamePacketListenerImpl.class);
        final ServerGamePacketListenerImpl second = mock(ServerGamePacketListenerImpl.class);
        doThrow(new IllegalStateException("closed")).when(first).cartridge$sendAll(any());

        final SendBatch batch = new SendBatch();
        final Packet<?> shared = packet(1);
        final Packet<?> own = packet(2);
        assertTrue(batch.add(first, shared));
        assertTrue(batch.add(second, shared));
        assertTrue(batch.add(second, own));
        assertFalse(batch.add(mock(ServerPlayerConnection.class), shared));

        final List<Throwable> failures = new ArrayList<>();
        batch.flush(failures::add);
        assertEquals(1, failures.size());
        verify(first).cartridge$sendAll(List.of(shared));
        verify(second).cartridge$sendAll(List.of(shared, own));

        batch.flush(failures::add);
        assertEquals(1, failures.size());
    }
}
