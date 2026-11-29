package com.mineinabyss.cartridge.perf;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Random;
import java.util.Set;
import net.minecraft.advancements.predicates.DataComponentMatchers;
import net.minecraft.advancements.predicates.ItemPredicate;
import net.minecraft.advancements.predicates.MinMaxBounds;
import net.minecraft.advancements.triggers.InventoryChangeTrigger;
import net.minecraft.core.HolderGetter;
import net.minecraft.core.component.DataComponentExactPredicate;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.tags.ItemTags;
import net.minecraft.world.entity.EntityEquipment;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import org.bukkit.support.RegistryHelper;
import org.bukkit.support.environment.AllFeatures;
import org.junit.jupiter.api.Test;

@AllFeatures
class InventoryChangeIndexTest {
    private static final Item[] ITEMS = {Items.DIRT, Items.STONE, Items.OAK_LOG, Items.BIRCH_LOG, Items.DIAMOND, Items.IRON_INGOT, Items.STICK, Items.APPLE};
    private static final Component NAME = Component.literal("named");

    private static InventoryChangeTrigger.TriggerInstance instance(final InventoryChangeTrigger.TriggerInstance.Slots slots, final ItemPredicate... predicates) {
        return new InventoryChangeTrigger.TriggerInstance(Optional.empty(), slots, List.of(predicates));
    }

    private static InventoryChangeTrigger.TriggerInstance instance(final ItemPredicate... predicates) {
        return instance(InventoryChangeTrigger.TriggerInstance.Slots.ANY, predicates);
    }

    private static Map<String, InventoryChangeTrigger.TriggerInstance> instances() {
        final HolderGetter<Item> items = RegistryHelper.registryAccess().lookupOrThrow(Registries.ITEM);
        final Map<String, InventoryChangeTrigger.TriggerInstance> result = new LinkedHashMap<>();
        result.put("dirt", InventoryChangeTrigger.TriggerInstance.hasItems(Items.DIRT).triggerInstance());
        result.put("stone", InventoryChangeTrigger.TriggerInstance.hasItems(Items.STONE).triggerInstance());
        result.put("dirt or diamond", instance(ItemPredicate.Builder.item().of(items, Items.DIRT, Items.DIAMOND).build()));
        result.put("logs tag", instance(ItemPredicate.Builder.item().of(items, ItemTags.LOGS).build()));
        result.put("no items, 3+ occupied", instance(new InventoryChangeTrigger.TriggerInstance.Slots(MinMaxBounds.Ints.atLeast(3), MinMaxBounds.Ints.ANY, MinMaxBounds.Ints.ANY)));
        result.put("4+ sticks", instance(ItemPredicate.Builder.item().of(items, Items.STICK).withCount(MinMaxBounds.Ints.atLeast(4)).build()));
        result.put("named apple", instance(ItemPredicate.Builder.item().of(items, Items.APPLE)
            .withComponents(DataComponentMatchers.Builder.components().exact(DataComponentExactPredicate.expect(DataComponents.CUSTOM_NAME, NAME)).build()).build()));
        result.put("any item predicate", instance(ItemPredicate.Builder.item().withCount(MinMaxBounds.Ints.atLeast(2)).build()));
        result.put("iron and diamond", instance(ItemPredicate.Builder.item().of(items, Items.IRON_INGOT).build(), ItemPredicate.Builder.item().of(items, Items.DIAMOND).build()));
        result.put("diamond, 2+ full slots", instance(new InventoryChangeTrigger.TriggerInstance.Slots(MinMaxBounds.Ints.ANY, MinMaxBounds.Ints.atLeast(2), MinMaxBounds.Ints.ANY),
            ItemPredicate.Builder.item().of(items, Items.DIAMOND).build()));
        return result;
    }

    private static ItemStack randomStack(final Random random) {
        if (random.nextInt(5) == 0) return ItemStack.EMPTY;
        final ItemStack stack = new ItemStack(ITEMS[random.nextInt(ITEMS.length)], 1 + random.nextInt(64));
        if (random.nextInt(4) == 0) stack.set(DataComponents.CUSTOM_NAME, NAME);
        return stack;
    }

    private record Counts(int full, int empty, int occupied) {
        static Counts of(final Inventory inventory) {
            int full = 0, empty = 0, occupied = 0;
            for (int slot = 0; slot < inventory.getContainerSize(); slot++) {
                final ItemStack stack = inventory.getItem(slot);
                if (stack.isEmpty()) {
                    empty++;
                } else {
                    occupied++;
                    if (stack.getCount() >= stack.getMaxStackSize()) full++;
                }
            }
            return new Counts(full, empty, occupied);
        }
    }

    private static Set<String> indexedMatches(final InventoryChangeIndex<String> index, final Inventory inventory, final ItemStack changed, final Counts counts) {
        final Set<String> matched = new HashSet<>();
        index.forEachCandidate(changed.isEmpty() ? null : changed.getItem(), (key, instance) -> {
            if (instance.matches(inventory, changed, counts.full(), counts.empty(), counts.occupied())) {
                assertTrue(matched.add(key), () -> key + " offered twice");
            }
        });
        return matched;
    }

    @Test
    void candidatesGiveTheSameMatchesAsTestingEveryInstance() {
        final Map<String, InventoryChangeTrigger.TriggerInstance> instances = instances();
        final InventoryChangeIndex<String> index = new InventoryChangeIndex<>();
        instances.forEach(index::add);
        final Random random = new Random(13);
        int matchedTotal = 0;
        for (int round = 0; round < 3000; round++) {
            final Inventory inventory = new Inventory(null, new EntityEquipment());
            final int filled = random.nextInt(12);
            for (int i = 0; i < filled; i++) {
                inventory.setItem(random.nextInt(36), randomStack(random));
            }
            final ItemStack changed = random.nextInt(3) == 0 ? randomStack(random) : inventory.getItem(random.nextInt(36));
            final Counts counts = Counts.of(inventory);
            final Set<String> expected = new HashSet<>();
            instances.forEach((key, instance) -> {
                if (instance.matches(inventory, changed, counts.full(), counts.empty(), counts.occupied())) expected.add(key);
            });
            assertEquals(expected, indexedMatches(index, inventory, changed, counts), () -> "changed " + changed);
            matchedTotal += expected.size();
        }
        assertTrue(matchedTotal > 1000, "random inventories match often enough to mean something");
    }

    @Test
    void lifecycle() {
        final Map<String, InventoryChangeTrigger.TriggerInstance> instances = instances();
        final InventoryChangeIndex<String> index = new InventoryChangeIndex<>();
        final Inventory inventory = new Inventory(null, new EntityEquipment());
        final ItemStack dirt = new ItemStack(Items.DIRT);
        final Counts counts = Counts.of(inventory);

        index.add("a", instances.get("dirt"));
        assertEquals(Set.of("a"), indexedMatches(index, inventory, dirt, counts));

        index.remove("a", instances.get("dirt"));
        assertTrue(indexedMatches(index, inventory, dirt, counts).isEmpty());
        assertTrue(index.bucket(Items.DIRT) == null, "empty buckets are dropped");

        index.add("a", instances.get("dirt or diamond"));
        index.remove("a", instances.get("dirt or diamond"));
        index.add("a", instances.get("stone"));
        assertTrue(indexedMatches(index, inventory, dirt, counts).isEmpty());
        assertEquals(Set.of("a"), indexedMatches(index, inventory, new ItemStack(Items.STONE), counts));

        index.remove("a", instances.get("stone"));
        index.add("a", instances.get("logs tag"));
        assertEquals(Set.of("a"), indexedMatches(index, inventory, new ItemStack(Items.OAK_LOG), counts));
        index.remove("a", instances.get("logs tag"));
        assertTrue(indexedMatches(index, inventory, new ItemStack(Items.OAK_LOG), counts).isEmpty());

        instances.forEach(index::add);
        assertFalse(indexedMatches(index, inventory, dirt, counts).isEmpty());
        index.clear();
        assertTrue(indexedMatches(index, inventory, dirt, counts).isEmpty());
        assertTrue(index.unindexed().isEmpty());
    }
}
