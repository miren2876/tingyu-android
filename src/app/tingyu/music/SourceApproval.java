package app.tingyu.music;

import java.util.concurrent.atomic.AtomicReference;

/** A displayed import review is one-shot; closing it abandons that exact draft. */
final class SourceApproval<T> {
    private final AtomicReference<T> draft;
    SourceApproval(T draft){this.draft=new AtomicReference<>(draft);}
    T confirm(){return draft.getAndSet(null);}
    void cancel(){draft.set(null);}
}
