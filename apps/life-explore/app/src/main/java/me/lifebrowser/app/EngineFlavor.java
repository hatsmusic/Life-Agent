package me.lifebrowser.app;

/** Build flavor: lite (WebView only) vs gecko (dual engine).
 *  build.sh regenerates this file into build/gen per edition;
 *  this checked-in copy is the lite default. */
public final class EngineFlavor {
    public static final boolean HAS_GECKO = false;
    public static final String EDITION = "lite";
    private EngineFlavor() { }
}
