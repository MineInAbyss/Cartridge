package com.mineinabyss.cartridge.perf;

import it.unimi.dsi.fastutil.objects.Object2ObjectLinkedOpenHashMap;
import it.unimi.dsi.fastutil.objects.Reference2ObjectOpenHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.BiConsumer;
import net.minecraft.advancements.predicates.ItemPredicate;
import net.minecraft.advancements.triggers.InventoryChangeTrigger;
import net.minecraft.core.Holder;
import net.minecraft.core.HolderSet;
import net.minecraft.world.item.Item;
import org.jspecify.annotations.NullMarked;
import org.jspecify.annotations.Nullable;

/**
 * Candidates are a superset of the matching criteria, so callers still run {@code TriggerInstance.matches} on each one
 */
@NullMarked
public final class InventoryChangeIndex<K> {
    private final Reference2ObjectOpenHashMap<Item, Object2ObjectLinkedOpenHashMap<K, InventoryChangeTrigger.TriggerInstance>> byItem = new Reference2ObjectOpenHashMap<>();
    private final Object2ObjectLinkedOpenHashMap<K, InventoryChangeTrigger.TriggerInstance> unindexed = new Object2ObjectLinkedOpenHashMap<>();

    /**
     * Null when the instance can match a stack whose item is not one of a fixed list
     */
    private static @Nullable List<Holder<Item>> indexedItems(final InventoryChangeTrigger.TriggerInstance instance) {
        final List<ItemPredicate> predicates = instance.items();
        if (predicates.size() != 1) return null;
        final ItemPredicate predicate = predicates.get(0);
        if (predicate.items().isEmpty()) return null;
        final HolderSet<Item> set = predicate.items().get();
        if (set.unwrapKey().isPresent()) return null;
        final List<Holder<Item>> holders = set.stream().toList();
        for (final Holder<Item> holder : holders) {
            if (!(holder instanceof Holder.Reference<Item> reference) || !reference.isBound()) return null;
        }
        return holders;
    }

    public void add(final K key, final InventoryChangeTrigger.TriggerInstance instance) {
        final List<Holder<Item>> items = indexedItems(instance);
        if (items == null) {
            this.unindexed.put(key, instance);
            return;
        }
        for (final Holder<Item> holder : items) {
            this.byItem.computeIfAbsent(holder.value(), item -> new Object2ObjectLinkedOpenHashMap<>()).put(key, instance);
        }
    }

    public void remove(final K key, final InventoryChangeTrigger.TriggerInstance instance) {
        final List<Holder<Item>> items = indexedItems(instance);
        if (items == null) {
            this.unindexed.remove(key);
            return;
        }
        for (final Holder<Item> holder : items) {
            final Object2ObjectLinkedOpenHashMap<K, InventoryChangeTrigger.TriggerInstance> bucket = this.byItem.get(holder.value());
            if (bucket != null) {
                bucket.remove(key);
                if (bucket.isEmpty()) {
                    this.byItem.remove(holder.value());
                }
            }
        }
    }

    public void clear() {
        this.byItem.clear();
        this.unindexed.clear();
    }

    /**
     * {@code item} is null for an empty changed stack, which no indexed criterion can match
     */
    public @Nullable Map<K, InventoryChangeTrigger.TriggerInstance> bucket(final @Nullable Item item) {
        return item == null ? null : this.byItem.get(item);
    }

    public Map<K, InventoryChangeTrigger.TriggerInstance> unindexed() {
        return this.unindexed;
    }

    public void forEachCandidate(final @Nullable Item item, final BiConsumer<K, InventoryChangeTrigger.TriggerInstance> action) {
        final Map<K, InventoryChangeTrigger.TriggerInstance> bucket = this.bucket(item);
        if (bucket != null) {
            bucket.forEach(action);
        }
        this.unindexed.forEach(action);
    }
}
