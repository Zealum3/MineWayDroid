package mw.core;

public interface Progress {
    void update(int done, int total, String stage);
    boolean cancelled();
}
