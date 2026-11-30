package mw.core;

import java.io.IOException;
import java.io.InputStream;
import java.nio.channels.SeekableByteChannel;
import java.util.List;

/** Abstraction over where a world lives (plain folder on JVM, SAF tree on Android). Paths use '/'. */
public interface WorldSource {
    /** File names directly inside dir ("" = world root). Empty list if missing. */
    List<String> list(String dir) throws IOException;
    boolean exists(String path) throws IOException;
    SeekableByteChannel openChannel(String path) throws IOException;
    InputStream openStream(String path) throws IOException;
}
