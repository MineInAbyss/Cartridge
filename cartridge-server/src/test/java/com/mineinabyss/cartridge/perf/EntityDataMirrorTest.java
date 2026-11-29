package com.mineinabyss.cartridge.perf;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.List;
import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.network.syncher.EntityDataSerializers;
import net.minecraft.network.syncher.SyncedDataHolder;
import net.minecraft.network.syncher.SynchedEntityData;
import org.bukkit.support.environment.AllFeatures;
import org.junit.jupiter.api.Test;

@AllFeatures
class EntityDataMirrorTest {
    private static final class Holder implements SyncedDataHolder {
        static final EntityDataAccessor<Float> FLOAT = SynchedEntityData.defineId(Holder.class, EntityDataSerializers.FLOAT);
        static final EntityDataAccessor<Byte> BYTE = SynchedEntityData.defineId(Holder.class, EntityDataSerializers.BYTE);

        float mirroredFloat = Float.NaN;
        byte mirroredByte = -1;
        final SynchedEntityData data;

        Holder(final float initialFloat, final byte initialByte) {
            this.data = new SynchedEntityData.Builder(this)
                .cartridge$defineMirrored(FLOAT, initialFloat, value -> this.mirroredFloat = value)
                .cartridge$defineMirrored(BYTE, initialByte, value -> this.mirroredByte = value)
                .build();
        }

        void assertMirrors() {
            assertEquals(this.data.get(FLOAT), this.mirroredFloat);
            assertEquals(this.data.get(BYTE), this.mirroredByte);
        }

        @Override
        public void onSyncedDataUpdated(final EntityDataAccessor<?> accessor) {
        }

        @Override
        public void onSyncedDataUpdated(final List<SynchedEntityData.DataValue<?>> updatedItems) {
        }
    }

    @Test
    void mirrorFollowsEveryWritePath() {
        final Holder holder = new Holder(1.0F, (byte) 0);
        holder.assertMirrors();

        holder.data.set(Holder.FLOAT, 7.5F);
        holder.data.set(Holder.BYTE, (byte) 5);
        holder.assertMirrors();
        assertEquals(7.5F, holder.mirroredFloat);

        holder.data.set(Holder.FLOAT, 7.5F, true);
        holder.data.set(Holder.BYTE, (byte) 9, true);
        holder.assertMirrors();

        holder.data.assignValues(List.of(
            SynchedEntityData.DataValue.create(Holder.FLOAT, 3.25F),
            SynchedEntityData.DataValue.create(Holder.BYTE, (byte) 0x41)
        ));
        holder.assertMirrors();
        assertEquals((byte) 0x41, holder.mirroredByte);

        holder.data.getItem(Holder.FLOAT).setValue(-2.0F);
        holder.data.getItem(Holder.BYTE).setValue((byte) 0x7F);
        holder.assertMirrors();
        assertEquals(-2.0F, holder.mirroredFloat);
    }

    @Test
    void definedValueIsMirrored() {
        final Holder holder = new Holder(20.0F, (byte) 3);
        holder.assertMirrors();
        assertEquals(20.0F, holder.mirroredFloat);
        assertEquals((byte) 3, holder.mirroredByte);
    }
}
