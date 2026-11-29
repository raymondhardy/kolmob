#!/usr/bin/env python3
"""Small source patches applied to the synced upstream core (fails loudly if upstream changed)."""
import os, sys
ROOT = os.path.join(os.path.dirname(os.path.dirname(os.path.abspath(__file__))), 'kolmafia-core/src/main/java')
PATCHES = [
    # The desktop's main() installs the Swing user interface; Kolmob leaves out swingui and sets its own (KolEngine).
    ('net/sourceforge/kolmafia/KoLmafia.java',
     'import net.sourceforge.kolmafia.swingui.SwingUserInterface;\n',
     '// Kolmob: no swingui\n'),
    ('net/sourceforge/kolmafia/KoLmafia.java',
     '    if (!StaticEntity.isHeadless()) {\n      UserInterfaceManager.set(new SwingUserInterface());\n      UserInterfaceManager.get().installEditorKits();\n    }\n',
     '    // Kolmob: KolEngine sets the user interface\n'),
    # Android ignores System.setProperty("user.dir"), so let the app choose the data root explicitly.
    ('net/java/dev/spellcast/utilities/UtilityConstants.java',
     '\tpublic static final File ROOT_LOCATION =\n\t\tBoolean.getBoolean( "useCWDasROOT" ) ?',
     '\tpublic static final File ROOT_LOCATION =\n\t\tSystem.getProperty( "kolmob.root" ) != null ?\n\t\tnew File( System.getProperty( "kolmob.root" ) ).getAbsoluteFile() :\n\t\tBoolean.getBoolean( "useCWDasROOT" ) ?'),
    # java.lang.Runtime.version() does not exist on Android; the "old Java" warnings are meaningless there.
    ('net/sourceforge/kolmafia/KoLmafia.java',
     'if (Runtime.version().feature() >= UPCOMING_MINIMUM_JAVA_VERSION) return List.of();',
     'if (true) return List.of(); // Android: no Runtime.version()'),
    # Scripts that ask a question (user_confirm, user_prompt, ...) wait in KoLmafiaCLI.getNextLine; let the app know
    # so it can show a dialog (the app then feeds the answer through System.in, see engine KolStdin).
    ('net/sourceforge/kolmafia/KoLmafiaCLI.java',
     '  public static final KoLmafiaCLI DEFAULT_SHELL = new KoLmafiaCLI(System.in);',
     '  public static final KoLmafiaCLI DEFAULT_SHELL = new KoLmafiaCLI(System.in);\n\n  /** Kolmob: called when a script is waiting for typed input. */\n  public static volatile java.util.function.Consumer<String> promptHook;'),
    ('net/sourceforge/kolmafia/KoLmafiaCLI.java',
     '      if (KoLmafiaCLI.this.queuedLines.isEmpty() && KoLmafiaCLI.this.retriever.isAlive()) {\n        PauseObject pauser = new PauseObject();',
     '      if (KoLmafiaCLI.promptHook != null\n          && KoLmafiaCLI.DEFAULT_SHELL == KoLmafiaCLI.this\n          && KoLmafiaCLI.this.queuedLines.isEmpty()) {\n        KoLmafiaCLI.promptHook.accept(message == null ? "" : message);\n      }\n\n      if (KoLmafiaCLI.this.queuedLines.isEmpty() && KoLmafiaCLI.this.retriever.isAlive()) {\n        PauseObject pauser = new PauseObject();'),
    # Kolmob: start only the thread that reads standard input (not the command processor that would run what is typed)
    ('net/sourceforge/kolmafia/KoLmafiaCLI.java',
     '  public void listenForCommands() {',
     '  /** Kolmob: lets scripts that ask a question read the answer from System.in (the app feeds it). */\n  public void startInputRetriever() {\n    if (!this.retriever.isAlive()) {\n      this.retriever.setDaemon(true);\n      this.retriever.start();\n    }\n  }\n\n  /**\n   * Kolmob: hands a waiting script its answer as is. Typed lines go through the reader, which turns an empty\n   * line into "no input yet", so a script could never be given an empty answer that way.\n   */\n  public void queueAnswer(final String line) {\n    synchronized (this.queuedLines) {\n      this.queuedLines.addLast(line);\n    }\n  }\n\n  public void listenForCommands() {'),
    # Memory: KoLmafia caches one fully parsed interpreter per script file. Autoscend's pre/post-adventure, choice and
    # combat scripts each import all of autoscend (~140 MB parsed each), which exhausts the phone's 512 MB heap after a few
    # dozen turns. Hold the cache through soft references so the runtime drops cached parses before running out of memory
    # (a dropped script is simply parsed again the next time it runs).
    ('net/sourceforge/kolmafia/KoLmafiaASH.java',
     '''  private static final HashMap<File, ScriptRuntime> INTERPRETERS = new HashMap<>();''',
     '''  private static final HashMap<File, java.lang.ref.SoftReference<ScriptRuntime>> INTERPRETERS =
      new HashMap<>();'''),
    ('net/sourceforge/kolmafia/KoLmafiaASH.java',
     '''    boolean createInterpreter = !KoLmafiaASH.TIMESTAMPS.containsKey(toExecute);
''',
     '''    boolean createInterpreter = !KoLmafiaASH.TIMESTAMPS.containsKey(toExecute);
    ScriptRuntime cached = null;
'''),
    ('net/sourceforge/kolmafia/KoLmafiaASH.java',
     '''      ScriptRuntime interpreter = KoLmafiaASH.INTERPRETERS.get(toExecute);
      if (interpreter instanceof AshRuntime) {''',
     '''      java.lang.ref.SoftReference<ScriptRuntime> ref = KoLmafiaASH.INTERPRETERS.get(toExecute);
      cached = ref == null ? null : ref.get();
      ScriptRuntime interpreter = cached;
      if (interpreter == null) {
        createInterpreter = true;
      } else if (interpreter instanceof AshRuntime) {'''),
    ('net/sourceforge/kolmafia/KoLmafiaASH.java',
     '''      KoLmafiaASH.INTERPRETERS.put(toExecute, interpreter);
    }

    return KoLmafiaASH.INTERPRETERS.get(toExecute);''',
     '''      KoLmafiaASH.INTERPRETERS.put(toExecute, new java.lang.ref.SoftReference<>(interpreter));
      return interpreter;
    }

    return cached;'''),
    ('net/sourceforge/kolmafia/KoLmafiaASH.java',
     '''    for (ScriptRuntime i : KoLmafiaASH.INTERPRETERS.values()) {
      if (i.getRelayRequest() != null) {''',
     '''    for (java.lang.ref.SoftReference<ScriptRuntime> ref : KoLmafiaASH.INTERPRETERS.values()) {
      ScriptRuntime i = ref.get();
      if (i != null && i.getRelayRequest() != null) {'''),
    # Kolmob: rebuild the passive skill bonuses on every recalculation. It costs ~30 lookups, and a missed
    # invalidation once left Ed with no stomach, liver or spleen bonuses (so every adventure was refused).
    ('net/sourceforge/kolmafia/Modifiers.java',
     '''      if (debug || Modifiers.availableSkillsChanged || passives == null) {''',
     '''      if (true) { // Kolmob: always rebuild'''),
    # Kolmob: only one thread at a time may compute and store the current bonuses, so an older computation can't
    # overwrite a newer one.
    ('net/sourceforge/kolmafia/KoLCharacter.java',
     '''  public static final void recalculateAdjustments(boolean debug) {''',
     '''  public static final synchronized void recalculateAdjustments(boolean debug) {'''),
    # Kolmob: pause button. The script thread waits here, just before its next request, while paused (see KolPause).
    ('net/sourceforge/kolmafia/request/GenericRequest.java',
     '''  @Override
  public void run() {
    if (GenericRequest.sessionId == null
        && !(this instanceof LoginRequest)''',
     '''  @Override
  public void run() {
    net.sourceforge.kolmafia.KolPause.awaitResume();
    if (GenericRequest.sessionId == null
        && !(this instanceof LoginRequest)'''),
    # Kolmob: KoLmafia keeps its fullness / drunkenness / spleen counts by adding each item's size to its own running total
    # and only corrects them when the game refuses ("too full"), so a wrong item size makes it think you are less full than
    # you are and a script keeps eating. After every eat, drink or chew, re-read the real numbers from the game (one status
    # call per item used, in the same request thread).
    ('net/sourceforge/kolmafia/request/UseItemRequest.java',
     '''  public void run() {
    if (GenericRequest.abortIfInFightOrChoice()) {
      return;
    }

    // Hide memento items from your familiars''',
     '''  public void run() {
    try {
      this.kolmobRunItem();
    } finally {
      this.kolmobReconcileConsumption();
    }
  }

  private void kolmobReconcileConsumption() {
    if ((this.consumptionType == ConsumptionType.EAT
            || this.consumptionType == ConsumptionType.DRINK
            || this.consumptionType == ConsumptionType.SPLEEN)
        && GenericRequest.sessionId != null) {
      ApiRequest.updateStatus(true);
    }
  }

  private void kolmobRunItem() {
    if (GenericRequest.abortIfInFightOrChoice()) {
      return;
    }

    // Hide memento items from your familiars'''),
    # Kolmob: the pause button must not hold up the login that renews a timed-out session.
    ('net/sourceforge/kolmafia/request/LoginRequest.java',
     '''  public static final boolean isInstanceRunning() {''',
     '''  /** Kolmob: true while this thread is logging in again after KoL timed the session out. */
  public static boolean kolmobTimingIn() {
    return Thread.holdsLock(LoginRequest.TIME_IN_LOCK) || LoginRequest.isTimingIn;
  }

  public static final boolean isInstanceRunning() {'''),
    # Kolmob: the character's bonuses (stomach/liver/spleen limits, etc.) are only recomputed when something calls
    # recalculateAdjustments(). KolmobCharacterGuard (our own file) keeps track of that: it recomputes stale bonuses
    # when a script reads them, notes when a limit mode ends and, for Ed, re-reads the character sheet after
    # each Underworld trip and logs anything that recalculates inside the Underworld. These patches only call into it.
    ('net/sourceforge/kolmafia/KoLCharacter.java',
     '''    LimitMode previous = KoLCharacter.limitMode;
    KoLCharacter.limitMode = limitmode;
''',
     '''    LimitMode previous = KoLCharacter.limitMode;
    KoLCharacter.limitMode = limitmode;
    KolmobCharacterGuard.modeChanged(previous, limitmode);
'''),
    ('net/sourceforge/kolmafia/KoLCharacter.java',
     '''  public static final double currentNumericModifier(final Modifier modifier) {
    return KoLCharacter.currentModifiers.getNumeric(modifier);
  }

  public static final double currentNumericModifier(final DoubleModifier modifier) {
    return KoLCharacter.currentModifiers.getDouble(modifier);
  }''',
     '''  public static final double currentNumericModifier(final Modifier modifier) {
    KolmobCharacterGuard.ensureFresh();
    return KoLCharacter.currentModifiers.getNumeric(modifier);
  }

  public static final double currentNumericModifier(final DoubleModifier modifier) {
    KolmobCharacterGuard.ensureFresh();
    return KoLCharacter.currentModifiers.getDouble(modifier);
  }'''),
    ('net/sourceforge/kolmafia/KoLCharacter.java',
     '''  public static final synchronized void recalculateAdjustments(boolean debug) {
    var withoutAccumulators = new Modifiers();''',
     '''  public static final synchronized void recalculateAdjustments(boolean debug) {
    final int kolmobSeen = KolmobCharacterGuard.recalculationStarting();
    var withoutAccumulators = new Modifiers();'''),
    ('net/sourceforge/kolmafia/KoLCharacter.java',
     '''            Modeable.getStateMap(),
            false));
    KoLCharacter.currentModifiers = withoutAccumulators;
  }
''',
     '''            Modeable.getStateMap(),
            false));
    KoLCharacter.currentModifiers = withoutAccumulators;
    KolmobCharacterGuard.recalculationDone(kolmobSeen);
  }
'''),
    ('net/sourceforge/kolmafia/KoLAdventure.java',
     '''  public boolean preValidateAdventure() {
''',
     '''  public boolean preValidateAdventure() {
    KolmobCharacterGuard.checkAfterUnderworld();

'''),
    # Kolmob: the diet planner asks what an item would give with or without Ode to Booze and milk of magnesium, before
    # they are cast or used. Upstream only answers for the current effects, so add an overload that takes them.
    ('net/sourceforge/kolmafia/persistence/ConsumablesDatabase.java',
     '''  public static double getAverageAdventures(Consumable consumable) {
    if (consumable == null) {''',
     '''  public static double getAverageAdventures(Consumable consumable) {
    return getAverageAdventures(
        consumable,
        Preferences.getBoolean("showGainsPerUnit"),
        KoLConstants.activeEffects.contains(ConsumablesDatabase.ODE),
        Preferences.getBoolean("milkOfMagnesiumActive"));
  }

  /** Kolmob: average adventures as if Ode to Booze and milk of magnesium were (or were not) active. */
  public static double getAverageAdventures(
      Consumable consumable, boolean perUnit, boolean odeEffect, boolean milk) {
    if (consumable == null) {'''),
    ('net/sourceforge/kolmafia/persistence/ConsumablesDatabase.java',
     '''    boolean perUnit = Preferences.getBoolean("showGainsPerUnit");
    Double range = null;''',
     '''    // Kolmob: perUnit, odeEffect and milk are parameters
    Double range = null;'''),
    ('net/sourceforge/kolmafia/persistence/ConsumablesDatabase.java',
     '''      boolean milk = Preferences.getBoolean("milkOfMagnesiumActive");
      boolean lunch =''',
     '''      // Kolmob: milk is a parameter
      boolean lunch ='''),
    ('net/sourceforge/kolmafia/persistence/ConsumablesDatabase.java',
     '''      boolean odeEffect = KoLConstants.activeEffects.contains(ConsumablesDatabase.ODE);
      boolean rowdyDrinker =''',
     '''      // Kolmob: odeEffect is a parameter
      boolean rowdyDrinker ='''),
]
bad = 0
for rel, old, new in PATCHES:
    p = os.path.join(ROOT, rel)
    s = open(p, encoding='utf-8').read()
    if new in s:
        continue
    if old not in s:
        print('PATCH FAILED (upstream changed?):', rel); bad += 1; continue
    open(p, 'w', encoding='utf-8').write(s.replace(old, new, 1))
    print('patched', rel)
sys.exit(1 if bad else 0)
