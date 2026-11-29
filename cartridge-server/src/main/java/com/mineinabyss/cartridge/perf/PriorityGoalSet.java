package com.mineinabyss.cartridge.perf;

import java.util.AbstractSet;
import java.util.Arrays;
import java.util.Iterator;
import java.util.NoSuchElementException;
import java.util.Objects;
import java.util.function.Predicate;
import net.minecraft.world.entity.ai.goal.WrappedGoal;
import org.jspecify.annotations.NullMarked;
import org.jspecify.annotations.Nullable;

/**
 * Goals in an array sorted by priority, from Leaf's BinaryGoalSet.
 * Goals of equal priority keep insertion order, as the linked set they replace did, so ties resolve like vanilla
 */
@NullMarked
public final class PriorityGoalSet extends AbstractSet<WrappedGoal> {
    private static final WrappedGoal[] EMPTY = {};

    private @Nullable WrappedGoal[] goals = EMPTY;
    private int size;

    @Override
    public int size() {
        return this.size;
    }

    /**
     * Backing array, valid up to {@link #size()}
     */
    public @Nullable WrappedGoal[] elements() {
        return this.goals;
    }

    @Override
    public void clear() {
        Arrays.fill(this.goals, 0, this.size, null);
        this.size = 0;
    }

    // First index whose priority is above the given one, so new goals go after their equals
    private int upperBound(final int priority) {
        int left = 0;
        int right = this.size;
        while (left < right) {
            final int mid = (left + right) >>> 1;
            if (Objects.requireNonNull(this.goals[mid]).getPriority() <= priority) {
                left = mid + 1;
            } else {
                right = mid;
            }
        }
        return left;
    }

    // WrappedGoal equality is by its goal, so the same goal at another priority is a duplicate, as in the linked set
    private int indexOf(final Object goal) {
        for (int i = 0; i < this.size; i++) {
            if (Objects.requireNonNull(this.goals[i]).equals(goal)) {
                return i;
            }
        }
        return -1;
    }

    @Override
    public boolean add(final WrappedGoal goal) {
        Objects.requireNonNull(goal);
        if (this.indexOf(goal) >= 0) {
            return false;
        }
        if (this.size == this.goals.length) {
            this.goals = Arrays.copyOf(this.goals, this.goals.length == 0 ? 4 : this.goals.length + (this.goals.length >> 1));
        }
        final int at = this.upperBound(goal.getPriority());
        System.arraycopy(this.goals, at, this.goals, at + 1, this.size - at);
        this.goals[at] = goal;
        this.size++;
        return true;
    }

    private void removeAt(final int index) {
        System.arraycopy(this.goals, index + 1, this.goals, index, this.size - index - 1);
        this.goals[--this.size] = null;
    }

    @Override
    public boolean remove(final Object obj) {
        final int index = this.indexOf(obj);
        if (index < 0) {
            return false;
        }
        this.removeAt(index);
        return true;
    }

    @Override
    public boolean removeIf(final Predicate<? super WrappedGoal> filter) {
        boolean removed = false;
        for (int i = this.size - 1; i >= 0; i--) {
            if (filter.test(Objects.requireNonNull(this.goals[i]))) {
                this.removeAt(i);
                removed = true;
            }
        }
        return removed;
    }

    @Override
    public boolean contains(final Object obj) {
        return this.indexOf(obj) >= 0;
    }

    @Override
    public Iterator<WrappedGoal> iterator() {
        return new Iterator<>() {
            private int cursor;
            private int last = -1;

            @Override
            public boolean hasNext() {
                return this.cursor < PriorityGoalSet.this.size;
            }

            @Override
            public WrappedGoal next() {
                if (!this.hasNext()) {
                    throw new NoSuchElementException();
                }
                this.last = this.cursor;
                return Objects.requireNonNull(PriorityGoalSet.this.goals[this.cursor++]);
            }

            @Override
            public void remove() {
                if (this.last < 0) {
                    throw new IllegalStateException();
                }
                PriorityGoalSet.this.removeAt(this.last);
                this.cursor = this.last;
                this.last = -1;
            }
        };
    }
}
