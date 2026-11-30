package mw.core;

import java.io.*;
import java.nio.channels.FileChannel;
import java.nio.channels.SeekableByteChannel;
import java.util.*;

public final class FileWorldSource implements WorldSource {
    private final File root;
    public FileWorldSource(File root) { this.root = root; }
    private File f(String p) { return p.isEmpty() ? root : new File(root, p); }

    @Override public List<String> list(String dir) {
        String[] n = f(dir).list();
        return n == null ? new ArrayList<String>() : new ArrayList<>(Arrays.asList(n));
    }
    @Override public boolean exists(String path) { return f(path).exists(); }
    @Override public SeekableByteChannel openChannel(String path) throws IOException {
        return new RandomAccessFile(f(path), "r").getChannel();
    }
    @Override public InputStream openStream(String path) throws IOException { return new FileInputStream(f(path)); }
}
