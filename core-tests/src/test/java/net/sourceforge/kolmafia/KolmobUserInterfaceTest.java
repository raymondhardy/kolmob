package net.sourceforge.kolmafia;

import static org.hamcrest.MatcherAssert.assertThat;
import static org.hamcrest.Matchers.is;

import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import org.junit.jupiter.api.Test;

/** Kolmob: user interface work runs in order on Kolmob's own thread, which the engine counts as the UI thread. */
public class KolmobUserInterfaceTest {
  private static final KolmobUserInterface UI = KolmobUserInterface.INSTANCE;

  private static void drain() throws InterruptedException {
    var done = new CountDownLatch(1);
    UI.invokeLater(done::countDown);
    assertThat(done.await(10, TimeUnit.SECONDS), is(true));
  }

  @Test
  public void countsItsOwnThreadAsTheUserInterfaceThread() throws Exception {
    var onUiThread = new AtomicBoolean(false);

    UI.invokeLater(() -> onUiThread.set(UI.isEventDispatchThread()));
    drain();

    assertThat(onUiThread.get(), is(true));
    assertThat(UI.isEventDispatchThread(), is(false));
  }

  @Test
  public void keepsRunningAfterATaskFails() throws Exception {
    var ran = new AtomicBoolean(false);

    UI.invokeLater(
        () -> {
          throw new IllegalStateException("expected by the test");
        });
    UI.invokeLater(() -> ran.set(true));
    drain();

    assertThat(ran.get(), is(true));
  }
}
