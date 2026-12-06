package net.sourceforge.kolmafia.swingui;

import net.sourceforge.kolmafia.ui.UserInterface;

/**
 * Kolmob leaves out the Swing GUI. KoLmafia.main() still names this class; Kolmob never calls main() and sets its own
 * user interface (KolmobUserInterface), so an empty one is enough to compile.
 */
public class SwingUserInterface implements UserInterface {}
