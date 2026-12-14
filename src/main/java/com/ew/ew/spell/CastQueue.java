package com.ew.ew.spell;

import java.util.ArrayDeque;
import java.util.function.Consumer;

/** All delayed spells have the same delay, so deadlines are ordered. */
public final class CastQueue<T> {
    private record Entry<T>(long due, T value) {}
    private final ArrayDeque<Entry<T>> queue = new ArrayDeque<>();

    public void release(long now, int delay, T value, Consumer<T> execute) {
        if (delay == 0) execute.accept(value);
        else queue.addLast(new Entry<>(now + delay, value));
    }

    public void tick(long now, Consumer<T> execute) {
        while (!queue.isEmpty() && queue.getFirst().due() <= now)
            execute.accept(queue.removeFirst().value());
    }

    public void removeIf(java.util.function.Predicate<T> test) {
        queue.removeIf(entry -> test.test(entry.value()));
    }

    public void clear() { queue.clear(); }
}
