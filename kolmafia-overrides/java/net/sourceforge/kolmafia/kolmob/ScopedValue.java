package net.sourceforge.kolmafia.kolmob;

/**
 * Stand-in for java.lang.ScopedValue (Java 25), which Android does not have. tools/apply_patches.py imports this
 * class into every core file that uses ScopedValue; the explicit import wins over java.lang. A binding is a
 * ThreadLocal set for the call and restored afterwards, so nesting behaves like the real thing. Bindings are not
 * inherited by other threads (upstream uses no StructuredTaskScope).
 */
public final class ScopedValue<T> {
  private final ThreadLocal<Object[]> slot = new ThreadLocal<>();

  private ScopedValue() {}

  public static <T> ScopedValue<T> newInstance() {
    return new ScopedValue<>();
  }

  public static <T> Carrier where(ScopedValue<T> key, T value) {
    return new Carrier(key, value);
  }

  public boolean isBound() {
    return slot.get() != null;
  }

  @SuppressWarnings("unchecked")
  public T get() {
    Object[] box = slot.get();
    if (box == null) throw new java.util.NoSuchElementException("ScopedValue not bound");
    return (T) box[0];
  }

  public T orElse(T other) {
    return isBound() ? get() : other;
  }

  @FunctionalInterface
  public interface CallableOp<R, X extends Throwable> {
    R call() throws X;
  }

  public static final class Carrier {
    private final ScopedValue<?> key;
    private final Object value;

    private Carrier(ScopedValue<?> key, Object value) {
      this.key = key;
      this.value = value;
    }

    public <R, X extends Throwable> R call(CallableOp<? extends R, X> op) throws X {
      Object[] previous = key.slot.get();
      key.slot.set(new Object[] {value});
      try {
        return op.call();
      } finally {
        if (previous == null) key.slot.remove();
        else key.slot.set(previous);
      }
    }

    public void run(Runnable op) {
      call(
          () -> {
            op.run();
            return null;
          });
    }
  }
}
