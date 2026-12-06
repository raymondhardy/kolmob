package net.sourceforge.kolmafia;

import java.util.ArrayList;
import java.util.List;
import net.java.dev.spellcast.utilities.LockableListModel;
import net.sourceforge.kolmafia.session.UserPrompt;
import net.sourceforge.kolmafia.ui.UserInterface;
import net.sourceforge.kolmafia.utilities.HTMLListEntry;

/**
 * Kolmob's user interface for the engine (see upstream devdoc/engine-ui-separation.md).
 *
 * <p>Work for the user interface thread (chat buffers, highlight refreshes) runs one task at a time on Kolmob's own
 * "kol-ui" thread, and the engine counts that thread as the user interface's: it then sends requests from another
 * thread instead of blocking it. Questions (UserPrompt) go to the app, which shows them as dialogs.
 */
public final class KolmobUserInterface implements UserInterface {
  public static final KolmobUserInterface INSTANCE = new KolmobUserInterface();

  private volatile boolean darkTheme = false;

  /** The last contact list KoL sent (/who, /friends), published as one immutable snapshot. */
  public record Contacts(int version, String title, List<String> names, List<Boolean> inChat) {}

  private volatile Contacts contacts = new Contacts(0, "", List.of(), List.of());

  private KolmobUserInterface() {}

  private static volatile Thread uiThread;

  private static final java.util.concurrent.ExecutorService UI_EXECUTOR =
      java.util.concurrent.Executors.newSingleThreadExecutor(
          r -> {
            Thread t = new Thread(r, "kol-ui");
            t.setDaemon(true);
            uiThread = t;
            return t;
          });

  @Override
  public void invokeLater(final Runnable runnable) {
    UI_EXECUTOR.execute(
        () -> {
          // Like Swing's event thread, keep running after a task fails
          try {
            runnable.run();
          } catch (Throwable e) {
            StaticEntity.printStackTrace(e);
          }
        });
  }

  @Override
  public boolean isEventDispatchThread() {
    return Thread.currentThread() == uiThread;
  }

  /** Tells scripts (is_dark_mode()) whether the app is showing its dark theme. */
  public void setDarkTheme(final boolean dark) {
    this.darkTheme = dark;
  }

  @Override
  public boolean isDarkTheme() {
    return this.darkTheme;
  }

  /** The newest contact list; its version goes up each time KoL sends one. */
  public Contacts contacts() {
    return this.contacts;
  }

  /**
   * KoLmafia hides the reply to /who and /friends from the chat buffer (useContactsFrame, on by default) and hands
   * the list here instead, where the desktop opens its contact list window. Kolmob keeps it for the chat screen.
   */
  @Override
  public void showChatContacts(final String title, final LockableListModel<HTMLListEntry> list) {
    List<String> names = new ArrayList<>();
    List<Boolean> inChat = new ArrayList<>();
    for (HTMLListEntry entry : list) {
      names.add(entry.getValue());
      // ContactManager colors players in chat black and the rest gray; the color is only in the HTML
      inChat.add(!entry.toString().contains("\"gray\""));
    }
    synchronized (this) {
      this.contacts = new Contacts(this.contacts.version() + 1, title, List.copyOf(names), List.copyOf(inChat));
    }
  }

  private volatile java.util.function.Consumer<UserPrompt<?>> promptListener;

  public void setPromptListener(final java.util.function.Consumer<UserPrompt<?>> listener) {
    this.promptListener = listener;
  }

  @Override
  public <R> void showPrompt(final UserPrompt<R> prompt) {
    var listener = this.promptListener;
    if (listener == null) {
      prompt.askOnConsole();
    } else {
      listener.accept(prompt);
    }
  }

  @Override
  public void beep() {
    // No terminal bell on the phone; chat notifications are the app's business.
  }
}
