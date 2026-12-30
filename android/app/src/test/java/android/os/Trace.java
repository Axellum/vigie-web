package android.os;

/** Traces nothing: the android.jar of the unit tests throws instead, and Compose traces each composition ({@code AskAgainTest}). */
public final class Trace {
  private Trace() {}

  public static void beginSection(String name) {}

  public static void endSection() {}
}
