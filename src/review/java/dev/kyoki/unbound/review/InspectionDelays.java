package dev.kyoki.unbound.review;

import java.util.concurrent.Executor;
import java.util.function.Consumer;

/** Private replay only. Hold one actual NBT callback or one formatted client task.
 * Mutations and assertions run on the render thread, including handoff from the formatter.
 */
public final class InspectionDelays {
    enum Hold { REPLY, WRITE }
    private static InspectionDelays active;
    private final Hold hold;
    private Runnable pending;
    private boolean released;
    int selections, publications, writes;

    InspectionDelays(Hold hold) {
        if (active != null) throw new IllegalStateException("Previous inspection still armed");
        this.hold = hold;
        active = this;
    }

    public static void selected() {
        if (active != null) active.selections++;
    }

    public static void reply(Runnable callback) {
        var trial = active;
        if (trial != null && trial.hold == Hold.REPLY && trial.selections == 1 && !trial.released)
            trial.hold(callback);
        else callback.run();
    }

    public static Executor delivery(Executor client) {
        var trial = active;
        if (trial == null || ++trial.publications != 1 || trial.hold != Hold.WRITE) return client;
        return task -> client.execute(() -> trial.hold(task));
    }

    public static Consumer<String> observe(Consumer<String> write) {
        var trial = active;
        if (trial == null) return write;
        return text -> {
            trial.writes++;
            write.accept(text);
        };
    }

    private void hold(Runnable action) {
        if (pending != null || released || this != active)
            throw new IllegalStateException("Unexpected inspection delivery");
        pending = action;
    }

    boolean ready() { return pending != null; }

    void release() {
        if (!ready() || released || this != active) throw new IllegalStateException("No pending inspection");
        released = true;
        Runnable callback = pending;
        pending = null;
        callback.run();
    }

    void finish(int expectedSelections, int expectedPublications, int expectedWrites) {
        if (!released || this != active || selections != expectedSelections
                || publications != expectedPublications || writes != expectedWrites)
            throw new IllegalStateException("Inspection counts " + selections + "/" + publications + "/" + writes);
        clear();
    }

    static void clear() { active = null; }
}
