#!/usr/bin/env python3
"""Small source patches applied to the synced upstream core (fails loudly if upstream changed)."""
import os, sys
ROOT = os.path.join(os.path.dirname(os.path.dirname(os.path.abspath(__file__))), 'kolmafia-core/src/main/java')
PATCHES = [
    # Android ignores System.setProperty("user.dir"), so let the app choose the data root explicitly.
    ('net/java/dev/spellcast/utilities/UtilityConstants.java',
     '\tpublic static final File ROOT_LOCATION =\n\t\tBoolean.getBoolean( "useCWDasROOT" ) ?',
     '\tpublic static final File ROOT_LOCATION =\n\t\tSystem.getProperty( "kolmob.root" ) != null ?\n\t\tnew File( System.getProperty( "kolmob.root" ) ).getAbsoluteFile() :\n\t\tBoolean.getBoolean( "useCWDasROOT" ) ?'),
    # Android 13 has no java.lang.Runtime.version(), and newer Android reports its own Java level, so the "update to
    # Java 25" warning at login is wrong on a phone.
    ('net/sourceforge/kolmafia/KoLmafia.java',
     'if (Runtime.version().feature() >= UPCOMING_MINIMUM_JAVA_VERSION) return List.of();',
     'if (true) return List.of(); // Android: no Runtime.version()'),
    # Headless, KoLmafia asks every question on the console. Kolmob is headless but shows questions as dialogs, so let
    # the user interface take them; upstream's default user interface still asks on the console.
    ('net/sourceforge/kolmafia/session/UserPrompt.java',
     '''    if (StaticEntity.isHeadless()) {
      return UserPromptConsole.ask(request);
    }

''',
     '''    // Kolmob: the user interface takes every question, headless or not

'''),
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
    # Kolmob: the pause button must not hold up the login that renews a timed-out session.
    ('net/sourceforge/kolmafia/request/LoginRequest.java',
     '''  public static final boolean isInstanceRunning() {''',
     '''  /** Kolmob: true while this thread is logging in again after KoL timed the session out. */
  public static boolean kolmobTimingIn() {
    return Thread.holdsLock(LoginRequest.TIME_IN_LOCK) || LoginRequest.isTimingIn;
  }

  public static final boolean isInstanceRunning() {'''),
    # Kolmob: binary relay replies (crimbo26.php sends its labyrinth map as gzip in application/octet-stream) must reach
    # the browser byte for byte. Copy of upstream PR #4032 (open 2026-12-15); delete these two once it is merged.
    ('net/sourceforge/kolmafia/request/GenericRequest.java',
     '''  private boolean retrieveServerReply(final InputStream istream) throws IOException {
    if (this.shouldUpdateDebugLog()) {
      RequestLogger.updateDebugLog("Retrieving server reply");
    }

    this.responseText = new String(ByteBufferUtilities.read(istream), StandardCharsets.UTF_8);
''',
     '''  protected boolean handleRawResponse(final byte[] body) {
    return false;
  }

  private boolean retrieveServerReply(final InputStream istream) throws IOException {
    if (this.shouldUpdateDebugLog()) {
      RequestLogger.updateDebugLog("Retrieving server reply");
    }

    byte[] body = ByteBufferUtilities.read(istream);

    if (this.handleRawResponse(body)) {
      return true;
    }

    this.responseText = new String(body, StandardCharsets.UTF_8);
'''),
    ('net/sourceforge/kolmafia/request/RelayRequest.java',
     '''  @Override
  public void formatResponse() {''',
     '''  @Override
  protected boolean handleRawResponse(final byte[] body) {
    var contentType = this.response.headers().firstValue("Content-Type").orElse("");
    if (!contentType.startsWith("application/octet-stream")) {
      return false;
    }

    this.rawByteBuffer = body;
    this.responseText = "";
    return true;
  }

  @Override
  public void formatResponse() {'''),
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
