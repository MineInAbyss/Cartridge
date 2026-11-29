package com.mineinabyss.cartridge.perf;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.List;
import net.minecraft.world.entity.ai.goal.Goal;
import net.minecraft.world.entity.ai.goal.WrappedGoal;
import org.junit.jupiter.api.Test;

class PriorityGoalSetTest {
    private static Goal goal() {
        return new Goal() {
            @Override
            public boolean canUse() {
                return false;
            }
        };
    }

    private static List<WrappedGoal> order(final PriorityGoalSet set) {
        final List<WrappedGoal> out = new ArrayList<>();
        set.forEach(out::add);
        return out;
    }

    @Test
    void sortsByPriorityAndKeepsInsertionOrderOnTies() {
        final PriorityGoalSet set = new PriorityGoalSet();
        final WrappedGoal look = new WrappedGoal(8, goal());
        final WrappedGoal float_ = new WrappedGoal(0, goal());
        final WrappedGoal randomLook = new WrappedGoal(8, goal());
        final WrappedGoal stroll = new WrappedGoal(5, goal());
        set.add(look);
        set.add(float_);
        set.add(randomLook);
        set.add(stroll);
        assertEquals(List.of(float_, stroll, look, randomLook), order(set));
    }

    @Test
    void sameGoalAtAnotherPriorityIsADuplicate() {
        final PriorityGoalSet set = new PriorityGoalSet();
        final Goal shared = goal();
        assertTrue(set.add(new WrappedGoal(3, shared)));
        assertFalse(set.add(new WrappedGoal(7, shared)));
        assertEquals(1, set.size());
        assertTrue(set.contains(new WrappedGoal(1, shared)));
        assertTrue(set.remove(new WrappedGoal(9, shared)));
        assertTrue(set.isEmpty());
    }

    @Test
    void removeIfAndIteratorRemoveKeepOrder() {
        final PriorityGoalSet set = new PriorityGoalSet();
        final List<WrappedGoal> goals = new ArrayList<>();
        for (int i = 0; i < 10; i++) {
            final WrappedGoal wrapped = new WrappedGoal(i % 3, goal());
            goals.add(wrapped);
            set.add(wrapped);
        }
        set.removeIf(g -> g == goals.get(4));
        final var it = set.iterator();
        it.next();
        it.remove();
        final List<WrappedGoal> remaining = order(set);
        assertEquals(8, remaining.size());
        for (int i = 1; i < remaining.size(); i++) {
            assertTrue(remaining.get(i - 1).getPriority() <= remaining.get(i).getPriority());
        }
    }
}
